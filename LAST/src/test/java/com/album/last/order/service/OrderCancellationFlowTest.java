package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.album.AlbumRepository;
import com.album.last.auth.LoginUser;
import com.album.last.notification.NotificationEntity;
import com.album.last.notification.NotificationRepository;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.notification.NotificationType;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTaskRecorder;
import static com.album.last.order.followup.OrderFollowupCause.*;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import com.album.last.waitlist.service.WaitlistFulfillmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 使用真实取消、递补、通知、付款和超时服务，模拟数据库及外部系统边界。
 * 不启动 Spring、不连接开发数据库，也不宣称验证了真实事务和并发锁。
 */
@ExtendWith(MockitoExtension.class)
class OrderCancellationFlowTest {
    @Mock private OrderRepository orders;
    @Mock private WaitlistEntryRepository entries;
    @Mock private OrderFollowupTaskRecorder recorder;
    @Mock private NotificationRepository notices;
    @Mock private AlbumRepository albums;
    @Mock private ActivityRepository activities;

    private WaitlistFulfillmentService fulfillment;
    private LocalDateTime planningTime;
    private OrderCancellationService cancellation;
    private OrderTimeoutService timeout;
    private FanOrderService payment;
    private OrderEntity original;
    private ActivityEntity activity;
    private final LoginUser owner = new LoginUser(12L, "fan12", UserRole.FAN);

    @BeforeEach
    void setUp() {
        fulfillment = new WaitlistFulfillmentService(
                entries, orders, recorder, new NotificationService(notices, org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class)), albums, activities);
        activity = new ActivityEntity();
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(LocalDateTime.now().minusHours(1));
        activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
        lenient().when(activities.findByIdForUpdate(2L)).thenReturn(Optional.of(activity));
        cancellation = new OrderCancellationService(orders, fulfillment);
        timeout = new OrderTimeoutService(orders, fulfillment);
        payment = new FanOrderService(orders, albums, activities, entries, timeout,
                mock(NotificationService.class), mock(RefundRequestRepository.class));
        original = new OrderEntity();
        original.setId(6L);
        original.setOrderNo("TEST-CANCEL-FLOW-6");
        original.setActivityId(2L);
        original.setAlbumId(4L);
        original.setMerchantId(3L);
        original.setUserId(12L);
        original.setSource(OrderSource.SECKILL);
        original.setStatus(OrderStatus.PENDING_PAYMENT);
        original.setUnitPrice(new BigDecimal("188.00"));
        original.setTotalAmount(new BigDecimal("188.00"));
        original.setQuantity(1);
        original.setCreatedAt(LocalDateTime.now());
        original.setUpdatedAt(original.getCreatedAt());
        original.setPaymentDeadline(original.getCreatedAt().plusMinutes(15));
        when(orders.findByIdForUpdate(6L)).thenReturn(Optional.of(original));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void cancelWithoutWaitlistReleasesOnlyOwnersQualification(boolean maintenanceEnabled) {
        activity.setMaintenanceEnabled(maintenanceEnabled);
        cancelAndPlan();
        assertEquals(OrderStatus.CLOSED, original.getStatus());
        assertEquals("用户主动取消", original.getCloseReason());
        verify(recorder).record(original, null);
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(notices);
    }

    @Test
    void cancelOffersNextUserANewOrderAndCreatesNotice() {
        WaitlistEntryEntity next = nextWaitingEntry();
        prepareNextUser(next);
        cancelAndPlan();
        assertNextOrderAndNotice(next);
        verify(recorder).record(eq(original), any(OrderEntity.class));
    }

    @Test
    void maintenanceStillClosesExpiredOrderAndRecordsReleaseTask() {
        activity.setMaintenanceEnabled(true);
        original.setPaymentDeadline(LocalDateTime.now().minusSeconds(1));

        assertTrue(timeout.closeIfExpired(6L));

        assertEquals(OrderStatus.CLOSED, original.getStatus());
        assertEquals("支付超时", original.getCloseReason());
        verify(recorder).recordDeferred(original, PAYMENT_TIMEOUT);
    }

    @Test
    void cancelWaitlistOrderMarksCancelledNotExpiredAndOffersNextUser() {
        WaitlistEntryEntity originalEntry = prepareOriginalOffer();
        WaitlistEntryEntity next = nextWaitingEntry();
        prepareNextUser(next);
        cancelAndPlan();
        assertEquals(WaitlistStatus.CANCELLED, originalEntry.getStatus());
        assertEquals(original.getClosedAt(), originalEntry.getCancelledAt());
        assertNull(originalEntry.getExpiredAt());
        assertNull(originalEntry.getFulfilledAt());
        assertNextOrderAndNotice(next);
    }

    @Test
    void cancelLastWaitlistOrderCancelsEntryAndReleasesStock() {
        WaitlistEntryEntity originalEntry = prepareOriginalOffer();
        cancelAndPlan();
        assertEquals(WaitlistStatus.CANCELLED, originalEntry.getStatus());
        assertNotNull(originalEntry.getCancelledAt());
        assertNull(originalEntry.getExpiredAt());
        verify(recorder).record(original, null);
        verifyNoInteractions(notices);
    }

    @Test
    void laterTimeoutMessageDoesNotReleaseCancelledOrderAgain() {
        cancellation.cancelPendingOrder(owner, 6L);
        original.setPaymentDeadline(LocalDateTime.now().minusMinutes(1));
        assertFalse(timeout.closeIfExpired(6L));
        assertEquals("用户主动取消", original.getCloseReason());
        verify(recorder).recordDeferred(original, USER_CANCELLED);
        verifyNoMoreInteractions(recorder);
        verify(orders, times(1)).save(original);
    }

    @Test
    void payingAnAlreadyCancelledOrderIsRejected() {
        cancellation.cancelPendingOrder(owner, 6L);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> payment.pay(owner, 6L));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertEquals(OrderStatus.CLOSED, original.getStatus());
        assertNull(original.getPaidAt());
        verify(recorder).recordDeferred(original, USER_CANCELLED);
        verifyNoMoreInteractions(recorder);
    }

    @Test
    void cancellationAfterSuccessfulPaymentIsRejectedWithoutStockRelease() {
        when(orders.save(original)).thenReturn(original);
        payment.pay(owner, 6L);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> cancellation.cancelPendingOrder(owner, 6L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(OrderStatus.PAID, original.getStatus());
        assertNotNull(original.getPaidAt());
        verifyNoInteractions(recorder, notices);
    }

    @Test
    void missingOriginalWaitlistRecordStopsBeforeExternalEffects() {
        original.setSource(OrderSource.WAITLIST);
        cancellation.cancelPendingOrder(owner, 6L);
        verify(recorder).recordDeferred(original, USER_CANCELLED);
        assertThrows(IllegalStateException.class,
                () -> fulfillment.fulfillAfterOrderCancelled(original, LocalDateTime.now()));
        verifyNoMoreInteractions(recorder);
        verifyNoInteractions(notices);
        verify(orders, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @EnumSource(value = WaitlistStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "OFFERED")
    void inconsistentOriginalWaitlistStateStopsBeforeReleasingStock(WaitlistStatus status) {
        WaitlistEntryEntity entry = prepareOriginalOffer();
        entry.setStatus(status);
        cancellation.cancelPendingOrder(owner, 6L);
        verify(recorder).recordDeferred(original, USER_CANCELLED);
        assertThrows(IllegalStateException.class,
                () -> fulfillment.fulfillAfterOrderCancelled(original, LocalDateTime.now()));
        assertEquals(status, entry.getStatus());
        verifyNoMoreInteractions(recorder);
        verifyNoInteractions(notices);
    }

    @Test
    void taskRecordingFailureIsPropagated() {
        IllegalStateException failure = new IllegalStateException("database unavailable");
        doThrow(failure).when(recorder).recordDeferred(original, USER_CANCELLED);
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> cancellation.cancelPendingOrder(owner, 6L)));
        verifyNoInteractions(notices);
    }

    private void cancelAndPlan() {
        cancellation.cancelPendingOrder(owner, 6L);
        verify(recorder).recordDeferred(original, USER_CANCELLED);
        planningTime = original.getClosedAt().plusSeconds(10);
        fulfillment.fulfillAfterOrderCancelled(original, planningTime);
    }

    private WaitlistEntryEntity prepareOriginalOffer() {
        original.setSource(OrderSource.WAITLIST);
        WaitlistEntryEntity entry = new WaitlistEntryEntity();
        entry.setId(20L);
        entry.setActivityId(2L);
        entry.setUserId(12L);
        entry.setStatus(WaitlistStatus.OFFERED);
        entry.setOrderId(6L);
        entry.setJoinedAt(original.getCreatedAt().minusMinutes(20));
        entry.setOfferedAt(original.getCreatedAt());
        when(entries.findByOrderId(6L)).thenReturn(Optional.of(entry));
        return entry;
    }

    private WaitlistEntryEntity nextWaitingEntry() {
        WaitlistEntryEntity entry = new WaitlistEntryEntity();
        entry.setId(21L);
        entry.setActivityId(2L);
        entry.setUserId(13L);
        entry.setStatus(WaitlistStatus.WAITING);
        entry.setJoinedAt(original.getCreatedAt().minusMinutes(10));
        return entry;
    }

    private void prepareNextUser(WaitlistEntryEntity next) {
        when(entries.findFirstByActivityIdAndStatusOrderByJoinedAtAsc(2L, WaitlistStatus.WAITING))
                .thenReturn(Optional.of(next));
        when(orders.saveAndFlush(any())).thenAnswer(invocation -> {
            OrderEntity created = invocation.getArgument(0);
            created.setId(7L);
            return created;
        });
    }

    private void assertNextOrderAndNotice(WaitlistEntryEntity next) {
        ArgumentCaptor<OrderEntity> orderCaptor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orders).saveAndFlush(orderCaptor.capture());
        OrderEntity created = orderCaptor.getValue();
        assertEquals(13L, created.getUserId());
        assertEquals(2L, created.getActivityId());
        assertEquals(4L, created.getAlbumId());
        assertEquals(3L, created.getMerchantId());
        assertEquals(1, created.getQuantity());
        assertEquals(new BigDecimal("188.00"), created.getUnitPrice());
        assertEquals(new BigDecimal("188.00"), created.getTotalAmount());
        assertEquals(OrderStatus.PENDING_PAYMENT, created.getStatus());
        assertEquals(OrderSource.WAITLIST, created.getSource());
        assertEquals(planningTime.plusMinutes(15), created.getPaymentDeadline());
        assertNotNull(created.getOrderNo());
        assertNotEquals(original.getOrderNo(), created.getOrderNo());
        assertEquals(WaitlistStatus.OFFERED, next.getStatus());
        assertEquals(7L, next.getOrderId());
        ArgumentCaptor<NotificationEntity> noticeCaptor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notices).save(noticeCaptor.capture());
        assertEquals(13L, noticeCaptor.getValue().getUserId());
        assertEquals(NotificationType.WAITLIST_OFFERED, noticeCaptor.getValue().getType());
        assertTrue(noticeCaptor.getValue().getContent().contains("限量专辑"));
    }
}
