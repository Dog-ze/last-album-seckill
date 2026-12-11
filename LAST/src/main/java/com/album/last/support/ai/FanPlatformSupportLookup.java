package com.album.last.support.ai;

import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class FanPlatformSupportLookup {

    private static final String ORDER_REQUIRED =
            "你想查哪笔订单？可以发送订单编号（例如 #388），或复制「已购专辑」里的完整订单号。";
    private static final String ARRIVAL_UNKNOWN =
            "平台暂时无法确认实际到账时间。需要进一步核实，可以点击「转人工」。";

    private final JdbcTemplate jdbc;
    private final OrderRepository orders;
    private final RefundRequestRepository refunds;

    @Transactional(readOnly = true)
    public LookupResult lookup(long conversationId, String number, boolean refundQuestion) {
        var scope = jdbc.query("""
                SELECT c.fan_id, c.order_id, c.lookup_order_id,
                       CASE WHEN c.lookup_source_message_id > COALESCE((
                           SELECT MAX(m.id) FROM fan_platform_message m
                           WHERE m.conversation_id = c.id AND m.sender_type = 'HANDOFF'
                       ), 0) THEN 1 ELSE 0 END AS has_lookup_context
                FROM fan_platform_conversation c WHERE c.id = ?
                """, (row, index) -> new OrderScope(row.getLong("fan_id"),
                row.getObject("order_id", Long.class),
                row.getObject("lookup_order_id", Long.class),
                row.getInt("has_lookup_context") == 1), conversationId).stream().findFirst();
        if (scope.isEmpty()) {
            return new LookupResult(null, "当前咨询已失效，请重新进入咨询。");
        }
        long fanId = scope.get().fanId();
        Optional<OrderEntity> order;
        if (number == null) {
            var current = scope.get();
            Long targetId = current.hasLookupContext() ? current.lookupOrderId() : current.orderId();
            if (targetId == null) {
                return new LookupResult(null, ORDER_REQUIRED);
            }
            order = orders.findByIdAndUserId(targetId, fanId);
        } else if (number.regionMatches(true, 0, "ALB", 0, 3)) {
            order = orders.findByOrderNoAndUserId(number, fanId);
        } else {
            try {
                order = orders.findByIdAndUserId(Long.parseLong(number), fanId);
            } catch (NumberFormatException invalidNumber) {
                return new LookupResult(null, "订单编号格式有误，请从订单页面复制后再发一次。");
            }
        }
        if (order.isEmpty()) {
            return new LookupResult(null, "当前账号下未找到这笔订单，请核对订单号。");
        }
        OrderEntity found = order.get();
        return new LookupResult(found.getId(), refundQuestion ? readRefundStatus(found) : describeOrderStatus(found));
    }

    private String describeOrderStatus(OrderEntity order) {
        return "该订单的状态是「" + switch (order.getStatus()) {
                    case PENDING_PAYMENT -> "待付款";
                    case PAID -> "已付款";
                    case CLOSED -> "已关闭";
                    case REFUNDED -> "已退款";
                } + "」。" + latestRefund(order)
                        .filter(request -> switch (request.getStatus()) {
                            case MERCHANT_REJECTED, PLATFORM_REJECTED -> true;
                            default -> false;
                        })
                        .map(FanPlatformSupportLookup::describeRefund).orElse("");
    }

    private String readRefundStatus(OrderEntity order) {
        if (order.getStatus() == OrderStatus.REFUNDED) {
            return "这笔订单已标记为「已退款」。" + ARRIVAL_UNKNOWN;
        }
        return latestRefund(order)
                .map(FanPlatformSupportLookup::describeRefund)
                .orElse("这笔订单暂未查到退款申请。");
    }

    private Optional<RefundRequestEntity> latestRefund(OrderEntity order) {
        return refunds.findFirstByOrderIdOrderByIdDesc(order.getId())
                .filter(request -> order.getUserId().equals(request.getFanId()));
    }

    private static String describeRefund(RefundRequestEntity request) {
        return switch (request.getStatus()) {
            case PENDING_MERCHANT -> "当前退款申请正在等待商家审核。"
                    + "需要进一步核实，可以点击「转人工」。";
            case MERCHANT_REJECTED -> "当前退款申请已被商家拒绝。"
                    + decisionReason(request);
            case PLATFORM_REVIEW -> "当前退款申请正在由平台审核。"
                    + "需要进一步核实，可以点击「转人工」。";
            case REFUNDED -> "当前退款申请已标记为「已退款」。" + ARRIVAL_UNKNOWN;
            case PLATFORM_REJECTED -> "当前退款申请已被平台拒绝。"
                    + decisionReason(request);
            case APPEAL_EXPIRED -> "当前退款申请的申诉期限已结束。"
                    + "仍有疑问，可以点击「转人工」。";
        };
    }

    private static String decisionReason(RefundRequestEntity request) {
        String reason = request.getDecisionReason();
        return reason == null || reason.isBlank() ? "审核记录未填写拒绝理由。" : "审核记录中的拒绝理由：" + reason;
    }

    public record LookupResult(Long orderId, String text) {
        public boolean found() {
            return orderId != null;
        }
    }

    private record OrderScope(long fanId, Long orderId, Long lookupOrderId, boolean hasLookupContext) {}
}
