package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.order.seckill.message.SeckillMessage;
import com.album.last.order.timeout.OrderTimeoutMessagePublisher;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SeckillOrderServiceTest {

    @Mock private SeckillRequestRepository seckillRequestRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private ActivityRepository activityRepository;
    @Mock private OrderTimeoutMessagePublisher orderTimeoutMessagePublisher;
    @InjectMocks private SeckillOrderService seckillOrderService;

    @Test
    void processingRequestCreatesPendingPaymentOrderWithFifteenMinuteDeadline() {
        SeckillRequestEntity request = processingRequest();
        when(seckillRequestRepository.findByRequestIdForUpdate("request-1")).thenReturn(Optional.of(request));
        when(activityRepository.findById(10L)).thenReturn(Optional.of(activity()));
        when(orderRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            order.setId(99L);
            return order;
        });

        LocalDateTime before = LocalDateTime.now();
        seckillOrderService.createOrder(message());
        LocalDateTime after = LocalDateTime.now();

        ArgumentCaptor<OrderEntity> orderCaptor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository).saveAndFlush(orderCaptor.capture());
        OrderEntity order = orderCaptor.getValue();
        assertEquals(1, order.getQuantity());
        assertEquals(OrderStatus.PENDING_PAYMENT, order.getStatus());
        assertEquals(new BigDecimal("99.00"), order.getTotalAmount());
        assertTrue(!order.getPaymentDeadline().isBefore(before.plusMinutes(15)));
        assertTrue(!order.getPaymentDeadline().isAfter(after.plusMinutes(15)));
        assertEquals(SeckillRequestStatus.SUCCESS, request.getStatus());
        assertEquals(99L, request.getOrderId());
        verify(orderTimeoutMessagePublisher).schedule(99L);
    }

    @Test
    void completedRequestIgnoresDuplicateMessage() {
        SeckillRequestEntity request = processingRequest();
        request.setStatus(SeckillRequestStatus.SUCCESS);
        when(seckillRequestRepository.findByRequestIdForUpdate("request-1")).thenReturn(Optional.of(request));

        seckillOrderService.createOrder(message());

        assertEquals(SeckillRequestStatus.SUCCESS, request.getStatus());
        verify(orderRepository, org.mockito.Mockito.never()).saveAndFlush(any());
    }

    @Test
    void existingActiveOrderRejectsAnotherRequestWithoutCreatingAnOrder() {
        when(seckillRequestRepository.findByRequestIdForUpdate("request-1"))
                .thenReturn(Optional.of(processingRequest()));
        when(orderRepository.existsByActivityIdAndUserIdAndStatusIn(
                org.mockito.ArgumentMatchers.eq(10L), org.mockito.ArgumentMatchers.eq(1L), any()))
                .thenReturn(true);
        org.mockito.Mockito.lenient().when(activityRepository.findById(10L)).thenReturn(Optional.of(activity()));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> seckillOrderService.createOrder(message()));
        verify(orderRepository, org.mockito.Mockito.never()).saveAndFlush(any());
        org.mockito.Mockito.verifyNoInteractions(orderTimeoutMessagePublisher);
    }

    @Test
    void namedActiveOrderConstraintIsTranslatedButOtherIntegrityErrorsAreNot() {
        when(seckillRequestRepository.findByRequestIdForUpdate("request-1"))
                .thenReturn(Optional.of(processingRequest()));
        when(activityRepository.findById(10L)).thenReturn(Optional.of(activity()));
        var cause = new org.hibernate.exception.ConstraintViolationException("duplicate",
                new java.sql.SQLException("duplicate"), "uk_order_activity_active_user");
        when(orderRepository.saveAndFlush(any())).thenThrow(
                new org.springframework.dao.DataIntegrityViolationException("insert", cause));
        org.junit.jupiter.api.Assertions.assertThrows(DuplicateActiveOrderException.class,
                () -> seckillOrderService.createOrder(message()));
        var other = new org.springframework.dao.DataIntegrityViolationException("other constraint");
        org.mockito.Mockito.doThrow(other).when(orderRepository).saveAndFlush(any());
        org.junit.jupiter.api.Assertions.assertSame(other,
                org.junit.jupiter.api.Assertions.assertThrows(
                        org.springframework.dao.DataIntegrityViolationException.class,
                        () -> seckillOrderService.createOrder(message())));
    }

    @Test
    void previouslyRejectedRequestCannotCreateOrderEvenAfterOriginalOrderCloses() {
        var request = processingRequest();
        request.setStatus(SeckillRequestStatus.COMPENSATING);
        request.setFailureReason(DuplicateActiveOrderException.FAILURE_REASON);
        when(seckillRequestRepository.findByRequestIdForUpdate("request-1"))
                .thenReturn(Optional.of(request));
        assertEquals(SeckillOrderService.CreationResult.COMPENSATION_REQUIRED, seckillOrderService.createOrder(message()));
        org.mockito.Mockito.verifyNoInteractions(orderRepository, activityRepository, orderTimeoutMessagePublisher);
    }


    @Test void mismatchedMessageCannotCreateAnOrder() {
        when(seckillRequestRepository.findByRequestIdForUpdate("request-1")).thenReturn(Optional.of(processingRequest()));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
            () -> seckillOrderService.createOrder(new SeckillMessage("request-1",10L,2L)));
        org.mockito.Mockito.verifyNoInteractions(orderRepository, activityRepository, orderTimeoutMessagePublisher);
    }
    @Test void missingRequestIsNotSilentlyAcknowledged() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> seckillOrderService.createOrder(message()));
        org.mockito.Mockito.verifyNoInteractions(orderRepository, activityRepository, orderTimeoutMessagePublisher);
    }

    private SeckillMessage message() { return new SeckillMessage("request-1", 10L, 1L); }
    private SeckillRequestEntity processingRequest() {
        SeckillRequestEntity request = new SeckillRequestEntity();
        request.setRequestId("request-1"); request.setActivityId(10L); request.setUserId(1L);
        request.setStatus(SeckillRequestStatus.PROCESSING); return request;
    }
    private ActivityEntity activity() {
        ActivityEntity activity = new ActivityEntity();
        activity.setId(10L); activity.setMerchantId(3L); activity.setAlbumId(5L);
        activity.setPrice(new BigDecimal("99.00")); return activity;
    }
}
