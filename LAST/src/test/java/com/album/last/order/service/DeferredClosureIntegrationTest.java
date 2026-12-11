package com.album.last.order.service;

import com.album.last.activity.*;
import com.album.last.order.*;
import com.album.last.order.followup.*;
import com.album.last.auth.LoginUser;
import com.album.last.notification.service.NotificationService;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

/** Real H2 transactions: planning failure must not roll back the prior closure. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:deferred_close;MODE=MySQL;DB_CLOSE_DELAY=-1")
class DeferredClosureIntegrationTest {
    @Autowired ActivityRepository activities;
    @Autowired OrderRepository orders;
    @Autowired OrderFollowupTaskRepository tasks;
    @Autowired OrderTimeoutService timeout;
    @Autowired DeferredClosePlanner planner;
    @Autowired OrderCancellationService cancellations;
    @Autowired OrderFollowupWorker worker;
    @Autowired WaitlistEntryRepository entries;
    @Autowired FollowupRecoveryService recovery;
    @MockitoBean OrderFollowupRedis redis;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean NotificationService notifications;

    private OrderEntity pendingWaitlistOrder(LocalDateTime deadline) {
        var a = new ActivityEntity(); a.setMerchantId(1L); a.setAlbumId(1L); a.setName("deferred closure");
        a.setPrice(BigDecimal.ONE); a.setTotalStock(1); a.setAvailableStock(0); a.setPurchaseLimit(1);
        a.setPaymentTimeoutMinutes(15); a.setStatus(ActivityStatus.PUBLISHED);
        a.setSaleStartTime(LocalDateTime.now().minusHours(1)); a.setSaleEndTime(LocalDateTime.now().plusHours(1));
        a = activities.saveAndFlush(a);
        var order = new OrderEntity(); order.setOrderNo("deferred-" + System.nanoTime());
        order.setActivityId(a.getId()); order.setAlbumId(1L); order.setMerchantId(1L); order.setUserId(888L);
        order.setUnitPrice(BigDecimal.ONE); order.setTotalAmount(BigDecimal.ONE); order.setQuantity(1);
        order.setSource(OrderSource.WAITLIST); order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setPaymentDeadline(deadline);
        return orders.saveAndFlush(order);
    }

    @Test void cancellationSurvivesFailedPlanningAndRepairedTaskReleasesOnce() {
        OrderEntity order = pendingWaitlistOrder(LocalDateTime.now().plusMinutes(15));
        cancellations.cancelPendingOrder(new LoginUser(order.getUserId(), "fan", UserRole.FAN), order.getId());
        var task = tasks.findBySourceOrderId(order.getId()).orElseThrow();
        assertEquals(OrderFollowupCause.USER_CANCELLED, task.getPlanningCause());
        assertThrows(IllegalStateException.class, () -> planner.plan(task.getId()));
        assertEquals(OrderStatus.CLOSED, orders.findById(order.getId()).orElseThrow().getStatus());
        worker.process(task.getId());
        org.mockito.Mockito.verifyNoInteractions(redis);

        var entry = new WaitlistEntryEntity();
        entry.setActivityId(order.getActivityId());
        entry.setUserId(order.getUserId());
        entry.setOrderId(order.getId());
        entry.setStatus(WaitlistStatus.OFFERED);
        entry.setJoinedAt(LocalDateTime.now().minusMinutes(3));
        entries.saveAndFlush(entry);
        planner.plan(task.getId());
        planner.plan(task.getId());
        assertEquals(WaitlistStatus.CANCELLED, entries.findByOrderId(order.getId()).orElseThrow().getStatus());
        worker.process(task.getId());
        worker.process(task.getId());
        assertTrue(tasks.findById(task.getId()).orElseThrow().isCompleted());
        org.mockito.Mockito.verify(redis).execute(org.mockito.ArgumentMatchers.any());
    }

    @Test void legacyTimeoutTaskOffersWaitingUserOnlyOnce() {
        OrderEntity order = pendingWaitlistOrder(LocalDateTime.now().minusMinutes(1));
        var offered = new WaitlistEntryEntity();
        offered.setOrderId(order.getId());
        offered.setActivityId(order.getActivityId());
        offered.setUserId(order.getUserId());
        offered.setStatus(WaitlistStatus.OFFERED);
        entries.saveAndFlush(offered);

        var waiting = new WaitlistEntryEntity();
        waiting.setActivityId(order.getActivityId());
        waiting.setUserId(889L);
        entries.saveAndFlush(waiting);

        assertTrue(timeout.closeIfExpired(order.getId()));
        var task = tasks.findBySourceOrderId(order.getId()).orElseThrow();
        assertEquals(OrderFollowupCause.PAYMENT_TIMEOUT, task.getPlanningCause());
        task.setPlanningCause(null);
        tasks.saveAndFlush(task);

        // Fail after the replacement order was inserted, then retry the same durable task.
        org.mockito.Mockito.doThrow(new IllegalStateException("notice unavailable")).doCallRealMethod()
                .when(notifications).createWaitlistOfferedNotice(org.mockito.ArgumentMatchers.eq(889L),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
        assertThrows(IllegalStateException.class, () -> planner.plan(task.getId()));
        assertEquals(OrderStatus.CLOSED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(1, orders.findByActivityIdOrderByCreatedAtDesc(order.getActivityId()).size());
        assertEquals(WaitlistStatus.WAITING, entries.findById(waiting.getId()).orElseThrow().getStatus());
        assertTrue(tasks.findById(task.getId()).orElseThrow().getPlanningPending());

        planner.plan(task.getId());
        planner.plan(task.getId());
        var planned = tasks.findById(task.getId()).orElseThrow();
        assertFalse(planned.getPlanningPending());
        assertNotNull(planned.getTargetOrderId());
        assertEquals(WaitlistStatus.EXPIRED, entries.findById(offered.getId()).orElseThrow().getStatus());
        assertEquals(planned.getTargetOrderId(), entries.findById(waiting.getId()).orElseThrow().getOrderId());
        assertEquals(2, orders.findByActivityIdOrderByCreatedAtDesc(order.getActivityId()).size());
    }

    @Test void corruptWaitlistCannotPreventClosingAndCannotReleaseStock() {
        OrderEntity order = pendingWaitlistOrder(LocalDateTime.now().minusMinutes(1));
        assertTrue(timeout.closeIfExpired(order.getId()));
        var task = tasks.findBySourceOrderId(order.getId()).orElseThrow();
        assertTrue(task.getPlanningPending());
        assertEquals(OrderFollowupCause.PAYMENT_TIMEOUT, task.getPlanningCause());
        var failure = assertThrows(IllegalStateException.class, () -> planner.plan(task.getId()));
        recovery.failed(task.getId(), failure);
        assertEquals(OrderStatus.CLOSED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertTrue(tasks.findById(task.getId()).orElseThrow().getPlanningPending());
        assertFalse(tasks.findById(task.getId()).orElseThrow().isRedisDone());
        assertFalse(timeout.closeIfExpired(order.getId()));
        org.mockito.Mockito.verifyNoInteractions(redis);
    }
}
