package com.album.last.notification;

import com.album.last.notification.service.NotificationService;
import com.album.last.notification.realtime.NotificationCreated;
import com.album.last.order.OrderEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private NotificationService notificationService;

    @Test
    void merchantApprovalSavesNoticeAndSignalsApplicant() {
        notificationService.createMerchantActivationNotice(1001L, "测试商家");
        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals(NotificationType.MERCHANT_ACTIVATION, captor.getValue().getType());
        assertEquals(1001L, captor.getValue().getUserId());
        verify(eventPublisher).publishEvent(new NotificationCreated(1001L));
    }

    @Test
    void paymentSuccessNoticeIsSavedAndSignalsTheCorrectUser() {
        OrderEntity order = new OrderEntity();
        order.setUserId(1001L);
        order.setOrderNo("TEST-ORDER-1");
        notificationService.createPaymentSuccess(order);
        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals(NotificationType.PAYMENT_SUCCESS, captor.getValue().getType());
        assertEquals(1001L, captor.getValue().getUserId());
        assertTrue(captor.getValue().getContent().contains("TEST-ORDER-1"));
        verify(eventPublisher).publishEvent(new NotificationCreated(1001L));
    }

    @Test
    void createsWaitlistOfferNoticeWithPaymentDeadline() {
        LocalDateTime deadline = LocalDateTime.of(2026, 11, 4, 12, 0);

        notificationService.createWaitlistOfferedNotice(
                1001L,
                "LAST 首张限量实体专辑",
                deadline
        );

        ArgumentCaptor<NotificationEntity> captor =
                ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository).save(captor.capture());

        NotificationEntity notification = captor.getValue();
        assertEquals(1001L, notification.getUserId());
        assertEquals(NotificationType.WAITLIST_OFFERED, notification.getType());
        assertEquals("你已获得购买资格", notification.getTitle());
        assertTrue(notification.getContent().contains("LAST 首张限量实体专辑"));
        assertTrue(notification.getContent().contains("2026-11-04 12:00:00"));
    }
}
