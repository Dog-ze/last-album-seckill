package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.waitlist.service.WaitlistFulfillmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class OrderRefundService {

    private final OrderRepository orderRepository;
    private final ActivityRepository activityRepository;
    private final WaitlistFulfillmentService waitlistFulfillmentService;

    @Transactional
    public void refundPaidOrder(LoginUser loginUser, Long orderId, String refundReason) {
        if (refundReason == null || refundReason.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "退款理由不能为空"
            );
        }

        String normalizedRefundReason = refundReason.trim();

        if (normalizedRefundReason.length() > 200) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "退款理由不能超过 200 个字符"
            );
        }

        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "订单不存在"
                ));

        if (!order.getUserId().equals(loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "不能退款其他用户的订单"
            );
        }

        if (order.getStatus() != OrderStatus.PAID) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "只有已付款订单可以退款"
            );
        }

        ActivityEntity activity = activityRepository
                .findByIdForUpdate(order.getActivityId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "活动不存在"
                ));

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime refundDeadline = activity.getSaleEndTime().minusMinutes(5);

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "活动当前不允许退款"
            );
        }

        if (now.isBefore(activity.getSaleStartTime())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "活动尚未开始，暂不能退款"
            );
        }

        if (!now.isBefore(refundDeadline)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "活动结束前 5 分钟内不能退款"
            );
        }

        order.setStatus(OrderStatus.REFUNDED);
        order.setRefundedAt(now);
        order.setRefundReason(normalizedRefundReason);

        orderRepository.save(order);

        // 有候补时递补；没有候补时，由后续任务恢复 Redis 库存。
        waitlistFulfillmentService.fulfillAfterOrderRefunded(order, now);
    }
}
