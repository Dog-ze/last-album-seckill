package com.album.last.support.ai;

import com.album.last.merchant.MerchantRepository;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.refund.RefundRequestStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Service
@RequiredArgsConstructor
public class RefundReminderService {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String SELECT_ORDER = "请在「我的订单」中从对应订单进入咨询，再催办退款。";
    private final FanPlatformAiTaskStore tasks;
    private final JdbcTemplate jdbc;
    private final OrderRepository orders;
    private final RefundRequestRepository refunds;
    private final MerchantRepository merchants;
    private final NotificationService notifications;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String remind(FanPlatformAiTaskStore.Attempt attempt) {
        if (!tasks.lockCurrentAttempt(attempt)) {
            throw new IllegalStateException("客服任务已失效");
        }
        var scope = jdbc.query("""
                SELECT c.fan_id, c.order_id, c.lookup_order_id,
                       CASE WHEN c.lookup_source_message_id > COALESCE((
                           SELECT MAX(m.id) FROM fan_platform_message m
                           WHERE m.conversation_id = c.id AND m.sender_type = 'HANDOFF'
                       ), 0) THEN 1 ELSE 0 END AS recent_lookup
                FROM fan_platform_conversation c
                WHERE c.id = ? AND c.order_id IS NOT NULL
                """, (row, index) -> new Scope(row.getLong(1), row.getLong(2),
                        row.getObject(3, Long.class), row.getBoolean(4)),
                attempt.task().conversationId()).stream().findFirst();
        if (scope.isEmpty()) {
            return SELECT_ORDER;
        }

        // 与商家审批保持一致，先锁订单再锁退款申请。
        var current = scope.get();
        if (current.recentLookup() && !current.orderId().equals(current.lookupOrderId())) {
            return "刚查询的订单与本会话关联的订单不一致，尚未发送催办。请从目标订单详情进入咨询后再催办。";
        }
        var order = orders.findByIdForUpdate(scope.get().orderId()).orElse(null);
        if (order == null || !order.getUserId().equals(scope.get().fanId())) {
            return SELECT_ORDER;
        }
        var request = refunds.findFirstByOrderIdOrderByIdDesc(order.getId())
                .flatMap(latest -> refunds.findByIdForUpdate(latest.getId())).orElse(null);
        if (request == null) {
            return "这笔订单还没有退款申请。";
        }
        if (!request.getOrderId().equals(order.getId()) || !request.getFanId().equals(order.getUserId())
                || !request.getMerchantId().equals(order.getMerchantId())) {
            return SELECT_ORDER;
        }
        if (order.getStatus() == OrderStatus.REFUNDED) {
            return "这笔订单已经退款。";
        }
        if (request.getStatus() != RefundRequestStatus.PENDING_MERCHANT) {
            return switch (request.getStatus()) {
                case MERCHANT_REJECTED -> "商家已拒绝这笔退款，请在订单页面查看原因。";
                case PLATFORM_REVIEW -> "这笔退款正在由平台审核。";
                case PLATFORM_REJECTED -> "平台已拒绝这笔退款，请到订单页面查看处理结果。";
                case APPEAL_EXPIRED -> "这笔退款的申诉期已结束。";
                case REFUNDED -> "这笔退款已处理完成。";
                case PENDING_MERCHANT -> throw new IllegalStateException("退款状态异常");
            };
        }
        if (order.getStatus() != OrderStatus.PAID) {
            return "当前订单状态需要核实，可以转人工客服。";
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(request.getRemindAfter())) {
            return "退款申请仍待商家审核，最早可在 " + TIME.format(request.getRemindAfter()) + " 催办。";
        }
        String interventionHint = now.isBefore(request.getExpireAt()) ? ""
                : "如需平台接手审核，可点击本会话的「申请平台介入」。";
        if (request.getRemindedAt() != null) {
            return "此前已于 " + TIME.format(request.getRemindedAt()) + " 提醒商家审核这笔退款。" + interventionHint;
        }
        var merchant = merchants.findById(request.getMerchantId())
                .orElseThrow(() -> new IllegalStateException("缺少商家账号记录"));
        notifications.createRefundReminder(merchant.getUserId(), order.getOrderNo());
        request.setRemindedAt(now);
        return "已提醒商家审核这笔退款申请。" + interventionHint;
    }

    private record Scope(Long fanId, Long orderId, Long lookupOrderId, boolean recentLookup) {}
}
