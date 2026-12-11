package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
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
import java.time.temporal.ChronoUnit;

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
        String rejectionReason = RefundApplicationWindow.rejectionReason(activity, now);
        if (rejectionReason != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, rejectionReason);
        }

        persistRefund(order, normalizedRefundReason, now);
    }

    /** 审核事务已锁定订单与申请。受理时已校验退款窗口。 */
    LocalDateTime executeApprovedRefund(OrderEntity order, String refundReason) {
        if (order.getStatus() != OrderStatus.PAID) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "只有已付款订单可以退款");
        }

        activityRepository.findByIdForUpdate(order.getActivityId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        persistRefund(order, refundReason, now);
        return now;
    }

    private void persistRefund(OrderEntity order, String refundReason, LocalDateTime now) {
        order.setStatus(OrderStatus.REFUNDED);
        order.setRefundedAt(now);
        order.setRefundReason(refundReason);

        orderRepository.save(order);

        // 退款结果和待处理任务在同一事务内提交。
        waitlistFulfillmentService.enqueueAfterRefunded(order);
    }
}
