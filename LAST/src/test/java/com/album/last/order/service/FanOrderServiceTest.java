package com.album.last.order.service;

import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.refund.RefundRequestStatus;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.vo.OrderResponse;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FanOrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private AlbumRepository albumRepository;

    @Mock
    private WaitlistEntryRepository waitlistEntryRepository;

    @Mock
    private ActivityRepository activityRepository;

    @Mock
    private OrderTimeoutService orderTimeoutService;

    @Mock
    private NotificationService notificationService;

    @Mock
    private RefundRequestRepository refundRequestRepository;

    @InjectMocks
    private FanOrderService fanOrderService;

    @Test
    void currentUserCanViewOwnOrdersWithAlbumInformation() {
        OrderEntity order = pendingOrder(10L, 1L);
        AlbumEntity album = album(5L);

        when(orderRepository.findByUserIdOrderByCreatedAtDesc(1L))
                .thenReturn(List.of(order));
        when(albumRepository.findAllById(any()))
                .thenReturn(List.of(album));

        List<OrderResponse> responses = fanOrderService
                .getMyOrders(loginUser(1L));

        assertEquals(1, responses.size());

        OrderResponse response = responses.get(0);
        assertEquals(10L, response.getId());
        assertEquals("LAST 首张限量实体专辑", response.getAlbumName());
        assertEquals("LAST", response.getArtistName());
        assertEquals(OrderStatus.PENDING_PAYMENT, response.getStatus());
        assertTrue(response.isCanPay());
        assertFalse(response.isPaymentExpired());

        verify(orderRepository).findByUserIdOrderByCreatedAtDesc(1L);
    }

    @Test
    void paidOrderCanBeRefundedOnlyFromSaleStartUntilFiveMinutesBeforeSaleEnd() {
        OrderEntity order = pendingOrder(10L, 1L);
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(LocalDateTime.now().minusMinutes(1));
        ActivityEntity activity = refundActivity(
                LocalDateTime.now().minusMinutes(10),
                LocalDateTime.now().plusMinutes(10)
        );

        when(orderRepository.findByUserIdOrderByCreatedAtDesc(1L))
                .thenReturn(List.of(order));
        when(albumRepository.findAllById(any()))
                .thenReturn(List.of(album(5L)));
        when(activityRepository.findAllById(any()))
                .thenReturn(List.of(activity));

        OrderResponse response = fanOrderService.getMyOrders(loginUser(1L)).get(0);

        assertTrue(response.isCanRefund());
        assertNotNull(response.getRefundDeadline());
    }

    @Test
    void paidOrderCannotBeRefundedWhenActivityIsNotPublished() {
        OrderEntity order = pendingOrder(10L, 1L);
        order.setStatus(OrderStatus.PAID);
        ActivityEntity activity = refundActivity(
                LocalDateTime.now().minusMinutes(10),
                LocalDateTime.now().plusMinutes(10)
        );
        activity.setStatus(ActivityStatus.FINISHED);

        when(orderRepository.findByUserIdOrderByCreatedAtDesc(1L))
                .thenReturn(List.of(order));
        when(albumRepository.findAllById(any()))
                .thenReturn(List.of(album(5L)));
        when(activityRepository.findAllById(any()))
                .thenReturn(List.of(activity));

        OrderResponse response = fanOrderService.getMyOrders(loginUser(1L)).get(0);

        assertFalse(response.isCanRefund());
    }

    @Test
    void orderListLoadsRefundSummariesTogetherAndBlocksActiveRequestsOnly() {
        LocalDateTime appliedAt = LocalDateTime.now().minusMinutes(2);
        OrderEntity awaitingReview = pendingOrder(10L, 1L);
        OrderEntity expiredAppeal = pendingOrder(11L, 1L);
        OrderEntity withoutRequest = pendingOrder(12L, 1L);
        List.of(awaitingReview, expiredAppeal, withoutRequest)
                .forEach(order -> order.setStatus(OrderStatus.PAID));
        RefundRequestEntity active = refundRequest(101L, 10L, RefundRequestStatus.PENDING_MERCHANT, appliedAt);
        RefundRequestEntity expired = refundRequest(102L, 11L, RefundRequestStatus.APPEAL_EXPIRED, appliedAt);

        when(orderRepository.findByUserIdOrderByCreatedAtDesc(1L))
                .thenReturn(List.of(awaitingReview, expiredAppeal, withoutRequest));
        when(activityRepository.findAllById(any())).thenReturn(List.of(
                refundActivity(appliedAt.minusMinutes(5), appliedAt.plusHours(1))
        ));
        when(refundRequestRepository.findLatestByOrderIds(Set.of(10L, 11L, 12L)))
                .thenReturn(List.of(expired, active));

        List<OrderResponse> responses = fanOrderService.getMyOrders(loginUser(1L));

        assertEquals(OrderStatus.PAID, responses.get(0).getStatus());
        assertEquals(101L, responses.get(0).getRefundRequest().id());
        assertEquals(appliedAt, responses.get(0).getRefundRequest().appliedAt());
        assertFalse(responses.get(0).isCanRefund());
        assertEquals(RefundRequestStatus.APPEAL_EXPIRED, responses.get(1).getRefundRequest().status());
        assertTrue(responses.get(1).isCanRefund());
        assertNull(responses.get(2).getRefundRequest());
        assertTrue(responses.get(2).isCanRefund());
        verify(refundRequestRepository).findLatestByOrderIds(Set.of(10L, 11L, 12L));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void orderOwnerCanPayBeforeDeadline(boolean maintenanceEnabled) {
        OrderEntity order = pendingOrder(10L, 1L);
        AlbumEntity album = album(5L);
        ActivityEntity activity = refundActivity(
                LocalDateTime.now().minusHours(1), LocalDateTime.now().plusHours(1));
        activity.setMaintenanceEnabled(maintenanceEnabled);
        when(activityRepository.findById(2L)).thenReturn(Optional.of(activity));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));
        when(orderRepository.save(order))
                .thenReturn(order);
        when(albumRepository.findById(5L))
                .thenReturn(Optional.of(album));

        OrderResponse response = fanOrderService.pay(loginUser(1L), 10L);

        assertEquals(OrderStatus.PAID, order.getStatus());
        assertEquals(OrderStatus.PAID, response.getStatus());
        assertNotNull(response.getPaidAt());
        assertFalse(response.isCanPay());
        assertFalse(response.isPaymentExpired());
        verify(orderRepository).save(order);
        verify(notificationService).createPaymentSuccess(order);
    }

    @Test
    void existingWaitlistOrderCanBePaidAfterActivityEndsBeforeItsOwnDeadline() {
        OrderEntity order = pendingOrder(10L, 1L);
        order.setSource(com.album.last.order.OrderSource.WAITLIST);
        ActivityEntity activity = refundActivity(
                LocalDateTime.now().minusHours(1),
                LocalDateTime.now().minusMinutes(1));
        activity.setStatus(ActivityStatus.FINISHED);
        var entry = new com.album.last.waitlist.WaitlistEntryEntity();
        entry.setStatus(com.album.last.waitlist.WaitlistStatus.OFFERED);
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);
        when(activityRepository.findById(2L)).thenReturn(Optional.of(activity));
        when(waitlistEntryRepository.findByOrderId(10L)).thenReturn(Optional.of(entry));

        OrderResponse response = fanOrderService.pay(loginUser(1L), 10L);

        assertEquals(OrderStatus.PAID, response.getStatus());
        assertEquals(com.album.last.waitlist.WaitlistStatus.FULFILLED, entry.getStatus());
        assertNotNull(entry.getFulfilledAt());
        verify(orderTimeoutService, never()).closeIfExpired(any());
        verify(notificationService).createPaymentSuccess(order);
    }

    @Test
    void anotherUserCannotPaySomeoneElsesOrder() {
        OrderEntity order = pendingOrder(10L, 1L);

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> fanOrderService.pay(loginUser(2L), 10L)
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals("无权操作该订单", exception.getReason());
        verify(orderRepository, never()).save(order);
    }

    @Test
    void expiredPendingOrderIsClosedWhenUserTriesToPay() {
        OrderEntity order = pendingOrder(10L, 1L);
        order.setPaymentDeadline(LocalDateTime.now().minusSeconds(1));

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> fanOrderService.pay(loginUser(1L), 10L)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("订单已超过 15 分钟付款时间，已关闭", exception.getReason());
        verify(orderTimeoutService).closeIfExpired(10L);
    }

    @Test
    void paidOrderCannotBePaidAgain() {
        OrderEntity order = pendingOrder(10L, 1L);
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(LocalDateTime.now());

        when(orderRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(order));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> fanOrderService.pay(loginUser(1L), 10L)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("订单已付款，请勿重复操作", exception.getReason());
        verify(orderRepository, never()).save(order);
    }

    @Test
    void payingWaitlistOrderMarksWaitlistEntryFulfilled() {
        OrderEntity order = pendingOrder(10L, 1L);
        order.setSource(com.album.last.order.OrderSource.WAITLIST);
        WaitlistEntryEntity entry = new WaitlistEntryEntity();
        entry.setStatus(WaitlistStatus.OFFERED);

        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);
        when(waitlistEntryRepository.findByOrderId(10L))
                .thenReturn(Optional.of(entry));
        when(albumRepository.findById(5L)).thenReturn(Optional.of(album(5L)));

        fanOrderService.pay(loginUser(1L), 10L);

        assertEquals(WaitlistStatus.FULFILLED, entry.getStatus());
        assertNotNull(entry.getFulfilledAt());
        verify(waitlistEntryRepository).save(entry);
    }

    private LoginUser loginUser(Long userId) {
        return new LoginUser(userId, "fan" + userId, UserRole.FAN);
    }

    private RefundRequestEntity refundRequest(
            Long id, Long orderId, RefundRequestStatus status, LocalDateTime appliedAt
    ) {
        RefundRequestEntity request = new RefundRequestEntity();
        request.setId(id);
        request.setOrderId(orderId);
        request.setStatus(status);
        request.setAppliedAt(appliedAt);
        return request;
    }

    private OrderEntity pendingOrder(Long orderId, Long userId) {
        OrderEntity order = new OrderEntity();
        order.setId(orderId);
        order.setOrderNo("ALB202611040001");
        order.setActivityId(2L);
        order.setUserId(userId);
        order.setMerchantId(3L);
        order.setAlbumId(5L);
        order.setUnitPrice(new BigDecimal("99.00"));
        order.setQuantity(1);
        order.setTotalAmount(new BigDecimal("99.00"));
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setPaymentDeadline(LocalDateTime.now().plusMinutes(15));
        order.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        return order;
    }

    private AlbumEntity album(Long albumId) {
        AlbumEntity album = new AlbumEntity();
        album.setId(albumId);
        album.setName("LAST 首张限量实体专辑");
        album.setArtistName("LAST");
        album.setCoverUrl("/uploads/album-covers/last.jpg");
        return album;
    }

    private ActivityEntity refundActivity(LocalDateTime start, LocalDateTime end) {
        ActivityEntity activity = new ActivityEntity();
        activity.setId(2L);
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(start);
        activity.setSaleEndTime(end);
        return activity;
    }
}
