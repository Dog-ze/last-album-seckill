package com.album.last.activity;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.service.ActivityRepairPlanService;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistStatus;
import com.album.last.user.UserRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ActivityRepairPlanServiceTest {
    private final ActivityRepository activities = mock(ActivityRepository.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ActivityStockService stock = mock(ActivityStockService.class);
    private final ActivityRepairPlanService service = new ActivityRepairPlanService(new SeckillRedisKeys(false), activities, entityManager, redis, stock);
    private ActivityEntity activity;

    @BeforeEach
    void setup() {
        activity = new ActivityEntity();
        activity.setId(4L); activity.setName("测试活动"); activity.setTotalStock(20);
        activity.setMaintenanceEnabled(true);
        when(activities.findById(4L)).thenReturn(Optional.of(activity));
        when(stock.getStockKey(4L)).thenReturn("stock:4");
        when(stock.getPurchasedUsersKey(4L)).thenReturn("users:4");
        rows(OrderEntity.class, List.of()); rows(SeckillRequestEntity.class, List.of());
        rows(OrderFollowupTask.class, List.of()); rows(WaitlistEntryEntity.class, List.of());
        snapshot("20", List.of(), List.of());
    }

    @Test
    void matchingDataNeedsNoChangeButNeverGrantsExecution() {
        var plan = service.generate(admin(), 4L);
        assertEquals("NO_CHANGE", plan.conclusion());
        assertFalse(plan.executable());
        assertEquals(20L, plan.stock().suggestedStock());
        assertTrue(plan.qualification().missingUserIds().isEmpty());
        assertTrue(plan.qualification().extraUserIds().isEmpty());
        verify(activities, never()).save(any());
        verify(entityManager, never()).persist(any());
        verify(entityManager, never()).merge(any());
        verify(entityManager, never()).remove(any());
    }

    @Test
    void detectsStockDifferenceAndExtraQualification() {
        snapshot("19", List.of("12"), List.of());
        var plan = service.generate(admin(), 4L);
        assertEquals("REVIEW_REQUIRED", plan.conclusion());
        assertEquals(19L, plan.stock().currentStock());
        assertEquals(20L, plan.stock().suggestedStock());
        assertEquals(List.of("12"), plan.qualification().extraUserIds());
    }

    @Test
    void paidOrderReservesStockAndNeedsUserQualification() {
        rows(OrderEntity.class, List.of(order(OrderStatus.PAID)));
        snapshot("19", List.of(), List.of());
        var plan = service.generate(admin(), 4L);
        assertEquals(19L, plan.stock().suggestedStock());
        assertEquals(List.of("12"), plan.qualification().missingUserIds());
    }

    @Test
    void pendingOrderBlocksFurtherRepairButStillReservesStock() {
        rows(OrderEntity.class, List.of(order(OrderStatus.PENDING_PAYMENT)));
        snapshot("19", List.of("12"), List.of());
        var plan = service.generate(admin(), 4L);
        assertEquals("BLOCKED", plan.conclusion());
        assertEquals(1, plan.stock().pendingOrderCount());
        assertEquals(19L, plan.stock().suggestedStock());
    }

    @Test
    void processingRequestPreventsFinalStockAndUserEstimate() {
        rows(SeckillRequestEntity.class, List.of(new SeckillRequestEntity()));
        var plan = service.generate(admin(), 4L);
        assertEquals("BLOCKED", plan.conclusion());
        assertNull(plan.stock().suggestedStock());
        assertNull(plan.qualification().missingUserIds());
        assertNull(plan.qualification().extraUserIds());
    }

    @Test
    void maintenanceIsRequired() {
        activity.setMaintenanceEnabled(false);
        var plan = service.generate(admin(), 4L);
        assertEquals("BLOCKED", plan.conclusion());
        assertTrue(plan.blockers().stream().anyMatch(s -> s.contains("尚未开启维护")));
    }

    @Test
    void terminalTaskGetsSuggestionWithoutChangingTask() {
        var closed = order(OrderStatus.CLOSED);
        var task = task();
        rows(OrderEntity.class, List.of(closed));
        rows(OrderFollowupTask.class, List.of(task));
        snapshot("19", List.of(), List.of(0L));
        var plan = service.generate(admin(), 4L);
        assertEquals("REVIEW_REQUIRED", plan.conclusion());
        assertTrue(plan.tasks().get(0).terminalOrderChain());
        assertFalse(task.isRedisDone()); assertFalse(task.isCompleted());
    }

    @Test
    void liveTargetOrderCannotBeSuggestedAsFinished() {
        var target = order(OrderStatus.PAID); target.setId(73L); target.setUserId(13L);
        var task = task(); task.setTargetOrderId(73L); task.setToUserId(13L);
        rows(OrderEntity.class, List.of(order(OrderStatus.CLOSED), target));
        rows(OrderFollowupTask.class, List.of(task));
        snapshot("19", List.of("13"), List.of(0L));
        var plan = service.generate(admin(), 4L);
        assertEquals("BLOCKED", plan.conclusion());
        assertFalse(plan.tasks().get(0).terminalOrderChain());
    }

    @Test
    void completedRedisMarkerIsReportedWithoutReplayingTask() {
        rows(OrderEntity.class, List.of(order(OrderStatus.CLOSED)));
        rows(OrderFollowupTask.class, List.of(task()));
        snapshot("20", List.of(), List.of(1L));
        var plan = service.generate(admin(), 4L);
        assertTrue(plan.tasks().get(0).redisMarkerExists());
        assertTrue(plan.tasks().get(0).suggestion().contains("避免重复执行"));
    }

    @Test
    void activeWaitlistOrderWithoutMatchingEntryBlocksReview() {
        var order = order(OrderStatus.PAID); order.setSource(OrderSource.WAITLIST);
        rows(OrderEntity.class, List.of(order));
        snapshot("19", List.of("12"), List.of());
        var plan = service.generate(admin(), 4L);
        assertEquals("BLOCKED", plan.conclusion());
    }

    @Test
    void waitlistEntryMustAgreeWithOrderStatus() {
        var entry = new WaitlistEntryEntity();
        entry.setId(1L); entry.setActivityId(4L); entry.setUserId(12L);
        entry.setOrderId(72L); entry.setStatus(WaitlistStatus.OFFERED);
        rows(OrderEntity.class, List.of(order(OrderStatus.CLOSED)));
        rows(WaitlistEntryEntity.class, List.of(entry));
        assertEquals("BLOCKED", service.generate(admin(), 4L).conclusion());
    }

    @Test
    void duplicateActiveUserOrdersAreNotSilentlyAccepted() {
        var second = order(OrderStatus.PAID); second.setId(73L);
        rows(OrderEntity.class, List.of(order(OrderStatus.PAID), second));
        assertEquals("BLOCKED", service.generate(admin(), 4L).conclusion());
    }

    @Test
    void truncatedDatabaseRecordsCannotProduceSuggestedValues() {
        rows(OrderEntity.class, Collections.nCopies(5001, order(OrderStatus.PAID)));
        var plan = service.generate(admin(), 4L);
        assertEquals("BLOCKED", plan.conclusion()); assertNull(plan.stock());
        verifyNoInteractions(redis);
    }

    @Test
    void oversizedRedisSetIsNotTreatedAsEmpty() {
        rawSnapshot(List.of("string", "20", "set", "5001", List.of(), List.of()));
        var plan = service.generate(admin(), 4L);
        assertEquals("BLOCKED", plan.conclusion());
        assertNull(plan.qualification().extraUserIds());
    }

    @Test
    void missingAndInvalidStocksAreNotMistakenForZero() {
        for (String value : List.of("", "invalid")) {
            snapshot(value, List.of(), List.of());
            var plan = service.generate(admin(), 4L);
            assertNull(plan.stock().currentStock());
            assertEquals(20L, plan.stock().suggestedStock());
            assertEquals("REVIEW_REQUIRED", plan.conclusion());
        }
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void unavailableRedisDoesNotReturnAnInventedPlan() {
        when(redis.execute(any(DefaultRedisScript.class), anyList(), any(Object[].class)))
                .thenThrow(new RedisConnectionFailureException("offline"));
        var error = assertThrows(ResponseStatusException.class, () -> service.generate(admin(), 4L));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatusCode());
    }

    @Test
    void invalidIdAndNonAdminAreRejectedBeforeQueries() {
        assertThrows(ResponseStatusException.class, () -> service.generate(admin(), 0L));
        assertThrows(ResponseStatusException.class,
                () -> service.generate(new LoginUser(12L, "fan", UserRole.FAN), 4L));
        verifyNoInteractions(entityManager, redis);
    }

    private LoginUser admin() { return new LoginUser(1L, "admin", UserRole.ADMIN); }
    private OrderEntity order(OrderStatus status) {
        var order = new OrderEntity();
        order.setId(72L); order.setActivityId(4L); order.setUserId(12L);
        order.setQuantity(1); order.setStatus(status); order.setSource(OrderSource.SECKILL);
        return order;
    }
    private OrderFollowupTask task() {
        var task = new OrderFollowupTask();
        task.setId(60L); task.setActivityId(4L); task.setSourceOrderId(72L); task.setFromUserId(12L);
        return task;
    }
    @SuppressWarnings("unchecked")
    private <T> void rows(Class<T> type, List<T> records) {
        TypedQuery<T> query = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManager.createQuery(anyString(), eq(type))).thenReturn(query);
        when(query.getResultList()).thenReturn(records);
    }
    private void snapshot(String value, List<String> users, List<Long> markers) {
        rawSnapshot(List.of("string", value, users.isEmpty() ? "none" : "set", String.valueOf(users.size()), users, markers));
    }
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void rawSnapshot(List<?> values) {
        when(redis.execute(any(DefaultRedisScript.class), anyList(), any(Object[].class))).thenReturn(values);
    }
}
