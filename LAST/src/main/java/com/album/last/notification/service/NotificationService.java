package com.album.last.notification.service;

import com.album.last.notification.NotificationEntity;
import com.album.last.notification.NotificationRepository;
import com.album.last.notification.NotificationType;
import com.album.last.notification.realtime.NotificationCreated;
import com.album.last.notification.vo.NotificationResponse;
import com.album.last.order.OrderEntity;
import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

@Service
@AllArgsConstructor
public class NotificationService {

    private static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final NotificationRepository notificationRepository;

    private final ApplicationEventPublisher eventPublisher;

    /** 调用方持有订单锁并在事务中保存通知。 */
    public void createPaymentSuccess(OrderEntity order) {
        createOrderNotice(order, NotificationType.PAYMENT_SUCCESS, "模拟付款成功",
                "订单 " + order.getOrderNo() + " 已完成模拟付款，可在我的订单中查看。");
    }

    /** 调用方持有订单锁并在事务中标记提醒已发送。 */
    public void createPaymentReminder(OrderEntity order) {
        createOrderNotice(order, NotificationType.PAYMENT_REMINDER, "订单付款即将超时",
                "订单 " + order.getOrderNo() + " 请在 " + order.getPaymentDeadline().format(DATE_TIME_FORMATTER) + " 前完成付款。");
    }

    /** 由退款审核事务调用，推送在事务提交后执行。 */
    public void createRefundReviewResult(OrderEntity order, boolean approved) {
        String title = approved ? "退款申请已通过" : "商家已拒绝退款";
        String result = approved ? "已完成模拟退款。" : "的退款申请未通过，请在订单页查看拒绝理由。";
        createOrderNotice(order, NotificationType.REFUND_REVIEW_RESULT, title,
                "订单 " + order.getOrderNo() + result);
    }

    public void createPlatformRefundRejection(OrderEntity order, String reason) {
        createOrderNotice(
                order,
                NotificationType.REFUND_REVIEW_RESULT,
                "平台已拒绝退款（订单 " + order.getOrderNo() + "）",
                reason
        );
    }

    public void createRefundReminder(long merchantUserId, String orderNo) {
        createNotice(merchantUserId, NotificationType.REFUND_REMINDER, "退款申请催办",
                "订单 " + orderNo + " 的退款申请仍待审核，请前往退款管理查看。");
    }

    public void createRefundTransfer(Long userId, String content) {
        createNotice(userId, NotificationType.REFUND_TRANSFER, "退款已转平台审核", content);
    }

    private void createNotice(Long userId, NotificationType type, String title, String content) {
        NotificationEntity notice = new NotificationEntity();
        notice.setUserId(userId);
        notice.setType(type);
        notice.setTitle(title);
        notice.setContent(content);
        notificationRepository.save(notice);
        eventPublisher.publishEvent(new NotificationCreated(userId));
    }

    private void createOrderNotice(OrderEntity order, NotificationType type, String title, String content) {
        NotificationEntity notification = new NotificationEntity();
        notification.setUserId(order.getUserId());
        notification.setType(type);
        notification.setTitle(title);
        notification.setContent(content);
        notificationRepository.save(notification);
        eventPublisher.publishEvent(new NotificationCreated(order.getUserId()));
    }

    /**
     * 创建商家入驻审核通过通知。
     */
    @Transactional
    public void createMerchantActivationNotice(
            Long userId,
            String merchantName
    ) {
        NotificationEntity notification = new NotificationEntity();

        notification.setUserId(userId);
        notification.setType(
                NotificationType.MERCHANT_ACTIVATION
        );
        notification.setTitle("商家入驻审核已通过");
        notification.setContent(
                "“" + merchantName
                        + "”的入驻申请已通过。请确认启用商家账号，然后重新登录。"
        );

        notificationRepository.save(notification);
        eventPublisher.publishEvent(new NotificationCreated(userId));
    }

    /**
     * 创建候补递补成功通知。
     *
     * 通知保存后发布事件；
     * 实际推送由事务提交后的监听器执行。
     */
    @Transactional
    public void createWaitlistOfferedNotice(
            Long userId,
            String albumName,
            LocalDateTime paymentDeadline
    ) {
        NotificationEntity notification = new NotificationEntity();

        notification.setUserId(userId);
        notification.setType(
                NotificationType.WAITLIST_OFFERED
        );
        notification.setTitle("你已获得购买资格");
        notification.setContent(
                "你候补的“" + albumName
                        + "”已获得购买资格，请在 "
                        + paymentDeadline.format(DATE_TIME_FORMATTER)
                        + " 前前往“我的订单”完成付款。"
        );

        notificationRepository.save(notification);

        eventPublisher.publishEvent(
                new NotificationCreated(userId)
        );
    }

    /**
     * 查询商家启用通知。
     */
    public Optional<NotificationResponse> findMerchantActivationNotice(
            Long userId
    ) {
        return notificationRepository
                .findFirstByUserIdAndTypeAndReadAtIsNullOrderByCreatedAtDesc(
                        userId,
                        NotificationType.MERCHANT_ACTIVATION
                )
                .map(NotificationResponse::from);
    }

    /**
     * 确认商家启用通知。
     */
    @Transactional
    public void confirmMerchantActivation(Long userId) {
        NotificationEntity notification = notificationRepository
                .findFirstByUserIdAndTypeAndReadAtIsNullOrderByCreatedAtDesc(
                        userId,
                        NotificationType.MERCHANT_ACTIVATION
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "未找到待确认的商家启用通知"
                ));

        notification.setReadAt(LocalDateTime.now());

        notificationRepository.save(notification);
    }
}
