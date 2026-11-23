package com.album.last.waitlist.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import org.junit.jupiter.api.BeforeEach;
import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTaskRecorder;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WaitlistFulfillmentServiceTest {

    @Mock private WaitlistEntryRepository waitlistEntryRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderFollowupTaskRecorder taskRecorder;
    @Mock private ActivityRepository activityRepository;
    @Mock private NotificationService notificationService;
    @Mock private AlbumRepository albumRepository;
    @InjectMocks private WaitlistFulfillmentService waitlistFulfillmentService;

    @BeforeEach
    void activityExists() {
        ActivityEntity activity = new ActivityEntity();
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(LocalDateTime.now().minusDays(1));
        activity.setSaleEndTime(LocalDateTime.now().plusDays(1));
        when(activityRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
    }

    @Test
    void firstWaitingUserReceivesWaitlistOrderAndNotice() {
        OrderEntity closedOrder = closedOrder(OrderSource.SECKILL, 1001L);
        WaitlistEntryEntity entry = waitingEntry(2001L);
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);

        when(waitlistEntryRepository.findFirstByActivityIdAndStatusOrderByJoinedAtAsc(
                10L, WaitlistStatus.WAITING
        )).thenReturn(Optional.of(entry));
        when(orderRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            order.setId(99L);
            return order;
        });
        when(albumRepository.findById(5L)).thenReturn(Optional.of(album()));

        waitlistFulfillmentService.fulfillAfterOrderClosed(closedOrder, now);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository).saveAndFlush(captor.capture());
        OrderEntity order = captor.getValue();
        assertEquals(2001L, order.getUserId());
        assertEquals(OrderSource.WAITLIST, order.getSource());
        assertEquals(OrderStatus.PENDING_PAYMENT, order.getStatus());
        assertEquals(now.plusMinutes(15), order.getPaymentDeadline());

        assertEquals(WaitlistStatus.OFFERED, entry.getStatus());
        assertEquals(99L, entry.getOrderId());
        assertEquals(now, entry.getOfferedAt());
        assertNotNull(order.getOrderNo());

        verify(taskRecorder).record(closedOrder, order);
        verify(notificationService).createWaitlistOfferedNotice(
                2001L,
                "LAST 首张限量实体专辑",
                now.plusMinutes(15)
        );
    }

    @Test
    void noWaitingUserReleasesExpiredUsersQualification() {
        OrderEntity closedOrder = closedOrder(OrderSource.SECKILL, 1001L);
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);

        when(waitlistEntryRepository.findFirstByActivityIdAndStatusOrderByJoinedAtAsc(
                10L, WaitlistStatus.WAITING
        )).thenReturn(Optional.empty());

        waitlistFulfillmentService.fulfillAfterOrderClosed(closedOrder, now);

        verify(taskRecorder).record(closedOrder, null);
        verify(orderRepository, never()).saveAndFlush(any());
        verify(notificationService, never()).createWaitlistOfferedNotice(
                any(), any(), any()
        );
    }

    @Test
    void expiredWaitlistOrderIsMarkedExpiredBeforeNextUserIsOffered() {
        OrderEntity closedOrder = closedOrder(OrderSource.WAITLIST, 2001L);
        closedOrder.setId(88L);
        WaitlistEntryEntity expiredEntry = waitingEntry(2001L);
        expiredEntry.setStatus(WaitlistStatus.OFFERED);
        WaitlistEntryEntity nextEntry = waitingEntry(2002L);
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);

        when(waitlistEntryRepository.findByOrderId(88L))
                .thenReturn(Optional.of(expiredEntry));
        when(waitlistEntryRepository.findFirstByActivityIdAndStatusOrderByJoinedAtAsc(
                10L, WaitlistStatus.WAITING
        )).thenReturn(Optional.of(nextEntry));
        when(orderRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            order.setId(99L);
            return order;
        });
        when(albumRepository.findById(5L)).thenReturn(Optional.of(album()));

        waitlistFulfillmentService.fulfillAfterOrderClosed(closedOrder, now);

        assertEquals(WaitlistStatus.EXPIRED, expiredEntry.getStatus());
        assertEquals(now, expiredEntry.getExpiredAt());
        assertEquals(WaitlistStatus.OFFERED, nextEntry.getStatus());
        verify(taskRecorder).record(org.mockito.ArgumentMatchers.eq(closedOrder), any(OrderEntity.class));
    }

    @Test
    void refundedWaitlistOrderIsMarkedRefundedBeforeNextUserIsOffered() {
        OrderEntity refundedOrder = closedOrder(OrderSource.WAITLIST, 2001L);
        refundedOrder.setId(88L);
        refundedOrder.setStatus(OrderStatus.REFUNDED);
        WaitlistEntryEntity fulfilledEntry = waitingEntry(2001L);
        fulfilledEntry.setStatus(WaitlistStatus.FULFILLED);
        WaitlistEntryEntity nextEntry = waitingEntry(2002L);
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);

        when(waitlistEntryRepository.findByOrderId(88L))
                .thenReturn(Optional.of(fulfilledEntry));
        when(waitlistEntryRepository.findFirstByActivityIdAndStatusOrderByJoinedAtAsc(
                10L, WaitlistStatus.WAITING
        )).thenReturn(Optional.of(nextEntry));
        when(orderRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            order.setId(99L);
            return order;
        });
        when(albumRepository.findById(5L)).thenReturn(Optional.of(album()));

        waitlistFulfillmentService.fulfillAfterOrderRefunded(refundedOrder, now);

        assertEquals(WaitlistStatus.REFUNDED, fulfilledEntry.getStatus());
        assertEquals(WaitlistStatus.OFFERED, nextEntry.getStatus());
        verify(taskRecorder).record(org.mockito.ArgumentMatchers.eq(refundedOrder), any(OrderEntity.class));
    }

    @Test
    void refundedOrderWithoutWaitingUserSchedulesStockRelease() {
        OrderEntity refundedOrder = closedOrder(OrderSource.SECKILL, 1001L);
        refundedOrder.setStatus(OrderStatus.REFUNDED);
        LocalDateTime now = LocalDateTime.of(2026, 11, 4, 10, 0);

        when(waitlistEntryRepository.findFirstByActivityIdAndStatusOrderByJoinedAtAsc(
                10L, WaitlistStatus.WAITING
        )).thenReturn(Optional.empty());

        waitlistFulfillmentService.fulfillAfterOrderRefunded(refundedOrder, now);

        verify(taskRecorder).record(refundedOrder, null);
        verify(orderRepository, never()).saveAndFlush(any());
        verify(notificationService, never()).createWaitlistOfferedNotice(
                any(), any(), any()
        );
    }

    private OrderEntity closedOrder(OrderSource source, Long userId) {
        OrderEntity order = new OrderEntity();
        order.setQuantity(1);
        order.setId(77L);
        order.setActivityId(10L);
        order.setUserId(userId);
        order.setMerchantId(3L);
        order.setAlbumId(5L);
        order.setUnitPrice(new BigDecimal("99.00"));
        order.setSource(source);
        order.setStatus(OrderStatus.CLOSED);
        return order;
    }

    private WaitlistEntryEntity waitingEntry(Long userId) {
        WaitlistEntryEntity entry = new WaitlistEntryEntity();
        entry.setActivityId(10L);
        entry.setUserId(userId);
        entry.setStatus(WaitlistStatus.WAITING);
        return entry;
    }

    private AlbumEntity album() {
        AlbumEntity album = new AlbumEntity();
        album.setId(5L);
        album.setName("LAST 首张限量实体专辑");
        return album;
    }
}
