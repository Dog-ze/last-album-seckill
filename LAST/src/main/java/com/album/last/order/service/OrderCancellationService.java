package com.album.last.order.service;

import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.waitlist.service.WaitlistFulfillmentService;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
@AllArgsConstructor
public class OrderCancellationService {

    private final OrderRepository orderRepository;
    private final WaitlistFulfillmentService waitlistFulfillmentService;

    /**
     * 用户主动取消待付款订单。
     *
     * 第一版只处理待付款订单。
     * 已付款订单取消和模拟退款在下一步处理。
     */
    @Transactional
    public void cancelPendingOrder(
            LoginUser loginUser,
            Long orderId
    ) {
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "订单不存在"
                ));

        if (!order.getUserId().equals(loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "不能取消其他用户的订单"
            );
        }

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "当前订单不是待付款状态，不能取消"
            );
        }

        LocalDateTime now = LocalDateTime.now();

        if (!now.isBefore(order.getPaymentDeadline())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "订单已超过付款时间，请等待系统关闭"
            );
        }

        order.setStatus(OrderStatus.CLOSED);
        order.setClosedAt(now);
        order.setCloseReason("用户主动取消");

        orderRepository.save(order);

        // 递补下一人；如果没有候补，则释放资格和库存。
        waitlistFulfillmentService.fulfillAfterOrderCancelled(order, now);
    }
}