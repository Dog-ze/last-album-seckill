package com.album.last.order.service;

import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.waitlist.service.WaitlistFulfillmentService;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@lombok.extern.slf4j.Slf4j
@Service
@AllArgsConstructor
public class OrderTimeoutService {

    private final OrderRepository orderRepository;
    private final WaitlistFulfillmentService waitlistFulfillmentService;

    /**
     * 关闭已经超过付款截止时间的待付款订单。
     *
     * 关闭后：
     * 1. 有候补用户：将资格转给候补用户；
     * 2. 没有候补用户：清除原用户资格并归还库存。
     *
     * @param orderId 订单 ID
     * @return true 表示本次实际关闭了订单
     */
    @Transactional
    public boolean closeIfExpired(Long orderId) {
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElse(null);

        // 订单不存在、已付款或已关闭时，不重复处理。
        if (order == null || order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now();

        // 还没有到付款截止时间，不关闭。
        if (now.isBefore(order.getPaymentDeadline())) {
            return false;
        }

        // 关闭订单。
        order.setStatus(OrderStatus.CLOSED);
        order.setClosedAt(now);
        order.setCloseReason("支付超时");
        orderRepository.save(order);

        // 处理候补递补，或者释放 Redis 抢购资格和库存。
        waitlistFulfillmentService.enqueueAfterExpired(order);

        OrderAudit.committed(log, "ORDER_TIMEOUT", null, orderId, order.getActivityId(), order.getUserId(), "CLOSED");
        return true;
    }
}