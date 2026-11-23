package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.order.seckill.message.SeckillMessage;
import com.album.last.order.timeout.OrderTimeoutMessagePublisher;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.hibernate.exception.ConstraintViolationException;

@lombok.extern.slf4j.Slf4j
@Service
@AllArgsConstructor
public class SeckillOrderService {
    public enum CreationResult { DONE, COMPENSATION_REQUIRED }

    private final SeckillRequestRepository seckillRequestRepository;
    private final OrderRepository orderRepository;
    private final ActivityRepository activityRepository;
    private final OrderTimeoutMessagePublisher orderTimeoutMessagePublisher;

    /**
     * RabbitMQ 消费后，真正创建待付款订单。
     */
    @Transactional
    public CreationResult createOrder(SeckillMessage message) {
        SeckillRequestEntity request = seckillRequestRepository
                .findByRequestIdForUpdate(message.requestId())
                .orElse(null);

        if (request == null) throw new IllegalStateException("Seckill request missing");
        request.validateMessage(message);
        if (request.isTerminal()) return CreationResult.DONE;
        request.requireNoOrder();
        if (request.getStatus() == SeckillRequestStatus.COMPENSATING) return CreationResult.COMPENSATION_REQUIRED;
        if (request.getStatus() != SeckillRequestStatus.PROCESSING) throw new IllegalStateException("Invalid request state");
        if (request.usesTrackedReservation() && !request.hasConfirmedReservation())
            throw new IllegalStateException("Reservation has not been confirmed");

        if (orderRepository.existsByActivityIdAndUserIdAndStatusIn(
                message.activityId(), message.userId(),
                List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID))) {
            throw new DuplicateActiveOrderException();
        }

        ActivityEntity activity = activityRepository
                .findById(message.activityId())
                .orElseThrow(() -> new IllegalStateException("活动不存在"));

        OrderEntity order = new OrderEntity();
        order.setOrderNo(generateOrderNo());
        order.setActivityId(activity.getId());
        order.setUserId(message.userId());
        order.setMerchantId(activity.getMerchantId());
        order.setAlbumId(activity.getAlbumId());
        order.setUnitPrice(activity.getPrice());
        order.setQuantity(1);
        order.setTotalAmount(activity.getPrice());
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setSource(OrderSource.SECKILL);

        // 已确定业务规则：付款时间固定为 15 分钟。
        order.setPaymentDeadline(LocalDateTime.now().plusMinutes(com.album.last.common.PaymentPolicy.TIMEOUT_MINUTES));

        OrderEntity savedOrder;
        try {
            savedOrder = orderRepository.saveAndFlush(order);
        } catch (DataIntegrityViolationException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof ConstraintViolationException violation
                        && isActiveOrderConstraint(violation.getConstraintName())) {
                    throw new DuplicateActiveOrderException(exception);
                }
            }
            throw exception;
        }

        markRequestSuccess(request, savedOrder.getId());
        orderTimeoutMessagePublisher.schedule(savedOrder.getId());
        OrderAudit.committed(log, "ORDER_CREATED", message.requestId(), savedOrder.getId(), message.activityId(), message.userId(), "SUCCESS");
        return CreationResult.DONE;
    }

    private boolean isActiveOrderConstraint(String name) {
        if (name == null) return false;
        // MySQL 可能返回 table.index，比较完整索引名而非模糊匹配错误文本。
        String normalized = name.replace("`", "").replace("\"", "");
        int dot = normalized.lastIndexOf('.');
        return "uk_order_activity_active_user".equalsIgnoreCase(normalized.substring(dot + 1));
    }

    /**
     * 标记秒杀请求为成功，并回填订单 ID。
     * @param request
     * @param orderId
     */
    private void markRequestSuccess(
            SeckillRequestEntity request,
            Long orderId
    ) {
        request.setReviewRequired(false);
        request.setStatus(SeckillRequestStatus.SUCCESS);
        request.setOrderId(orderId);
        request.setFailureReason(null);

        seckillRequestRepository.save(request);
    }

    /**
     * 生成订单号。
     *
     * 规则：ALB + 当前时间戳 + 随机 UUID 的前 10 位。
     */
    private String generateOrderNo() {
        return "ALB"
                + System.currentTimeMillis()
                + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 10);
    }
}
