package com.album.last.order.service;

import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.auth.LoginUser;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.refund.RefundRequestResponse;
import com.album.last.order.vo.OrderResponse;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@AllArgsConstructor
public class FanOrderService {

    private final OrderRepository orderRepository;
    private final AlbumRepository albumRepository;
    private final ActivityRepository activityRepository;
    private final WaitlistEntryRepository waitlistEntryRepository;

    // 统一处理超时订单。
    private final OrderTimeoutService orderTimeoutService;
    private final NotificationService notificationService;
    private final RefundRequestRepository refundRequestRepository;

    /**
     * 查询当前登录粉丝的订单。
     */
    @Transactional(readOnly = true)
    public List<OrderResponse> getMyOrders(LoginUser loginUser) {
        List<OrderEntity> orders = orderRepository
                .findByUserIdOrderByCreatedAtDesc(loginUser.getId());

        return toResponses(orders);
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> getMyOrders(LoginUser user, int page, int size, String status) {
        var pageable = com.album.last.common.PageLimits.of(page, size);
        List<OrderEntity> rows;
        if (status == null || status.isBlank()) rows = orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId(), pageable);
        else if ("PAID".equals(status)) rows = orderRepository.findByUserIdAndStatusInOrderByCreatedAtDesc(user.getId(), List.of(OrderStatus.PAID, OrderStatus.REFUNDED), pageable);
        else if ("PENDING_PAYMENT".equals(status)) rows = orderRepository.findByUserIdAndStatusInOrderByCreatedAtDesc(user.getId(), List.of(OrderStatus.PENDING_PAYMENT), pageable);
        else throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的订单筛选状态");
        return toResponses(rows);
    }
    private List<OrderResponse> toResponses(List<OrderEntity> orders) {
        if (orders.isEmpty()) {
            return List.of();
        }

        Set<Long> albumIds = orders.stream()
                .map(OrderEntity::getAlbumId)
                .collect(Collectors.toSet());

        Map<Long, AlbumEntity> albumMap = albumRepository
                .findAllById(albumIds)
                .stream()
                .collect(Collectors.toMap(
                        AlbumEntity::getId,
                        Function.identity()
                ));

        Set<Long> activityIds = orders.stream()
                .map(OrderEntity::getActivityId)
                .collect(Collectors.toSet());

        Map<Long, ActivityEntity> activityMap = activityRepository
                .findAllById(activityIds)
                .stream()
                .collect(Collectors.toMap(
                        ActivityEntity::getId,
                        Function.identity()
                ));

        Set<Long> orderIds = orders.stream().map(OrderEntity::getId).collect(Collectors.toSet());
        Map<Long, RefundRequestResponse> refundRequests = refundRequestRepository
                .findLatestByOrderIds(orderIds)
                .stream()
                .collect(Collectors.toMap(RefundRequestEntity::getOrderId, RefundRequestResponse::from));

        LocalDateTime now = LocalDateTime.now();

        return orders.stream()
                .map(order -> toResponse(
                        order,
                        albumMap.get(order.getAlbumId()),
                        activityMap.get(order.getActivityId()),
                        now,
                        refundRequests.get(order.getId())
                ))
                .toList();
    }

    /**
     * 模拟付款。
     *
     * 用户在截止时间前付款：订单变为已付款。
     * 用户在截止时间后付款：执行统一的超时关闭流程。
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public OrderResponse pay(LoginUser loginUser, Long orderId) {
        // 加锁，避免付款和超时关闭同时修改订单。
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "订单不存在"
                ));

        if (!order.getUserId().equals(loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权操作该订单"
            );
        }

        if (order.getStatus() == OrderStatus.PAID) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "订单已付款，请勿重复操作"
            );
        }

        if (order.getStatus() == OrderStatus.CLOSED) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "订单已关闭，不能付款"
            );
        }

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "当前订单状态不能付款"
            );
        }

        LocalDateTime now = LocalDateTime.now();

        if (!now.isBefore(order.getPaymentDeadline())) {
            // 订单已超时，统一执行关闭、候补递补或资格释放。
            orderTimeoutService.closeIfExpired(orderId);

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "订单已超过 15 分钟付款时间，已关闭"
            );
        }

        // 付款成功。
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(now);
        order.setClosedAt(null);
        order.setCloseReason(null);

        OrderEntity savedOrder = orderRepository.save(order);

        notificationService.createPaymentSuccess(savedOrder);

        // 如果是候补订单，付款成功后更新候补状态。
        markWaitlistFulfilled(savedOrder, now);

        AlbumEntity album = albumRepository
                .findById(savedOrder.getAlbumId())
                .orElse(null);

        ActivityEntity activity = activityRepository
                .findById(savedOrder.getActivityId())
                .orElse(null);

        return toResponse(savedOrder, album, activity, now, null);
    }

    /**
     * 候补订单付款成功后，将候补状态改为已兑现。
     */
    private void markWaitlistFulfilled(
            OrderEntity order,
            LocalDateTime now
    ) {
        if (order.getSource() != OrderSource.WAITLIST) {
            return;
        }

        waitlistEntryRepository.findByOrderId(order.getId())
                .ifPresent(entry -> {
                    entry.setStatus(WaitlistStatus.FULFILLED);
                    entry.setFulfilledAt(now);
                    waitlistEntryRepository.save(entry);
                });
    }

    /**
     * 将订单实体转换为粉丝端展示数据。
     */
    private OrderResponse toResponse(
            OrderEntity order,
            AlbumEntity album,
            ActivityEntity activity,
            LocalDateTime now,
            RefundRequestResponse refundRequest
    ) {
        boolean paymentExpired = order.getStatus() == OrderStatus.PENDING_PAYMENT
                && !now.isBefore(order.getPaymentDeadline());

        boolean canPay = order.getStatus() == OrderStatus.PENDING_PAYMENT
                && !paymentExpired;

        LocalDateTime saleStartTime = activity == null
                ? null
                : activity.getSaleStartTime();

        LocalDateTime refundDeadline = RefundApplicationWindow.deadline(activity);

        boolean canRefund = order.getStatus() == OrderStatus.PAID
                && (refundRequest == null || !refundRequest.status().blocksNewRequest())
                && RefundApplicationWindow.rejectionReason(activity, now) == null;

        return new OrderResponse(
                order.getId(),
                order.getOrderNo(),
                order.getActivityId(),
                order.getAlbumId(),
                album == null ? "专辑已不存在" : album.getName(),
                album == null ? "--" : album.getArtistName(),
                album == null ? null : album.getCoverUrl(),
                order.getTotalAmount(),
                order.getStatus(),
                order.getPaymentDeadline(),
                order.getPaidAt(),
                order.getRefundedAt(),
                order.getCreatedAt(),
                saleStartTime,
                refundDeadline,
                paymentExpired,
                canPay,
                canRefund,
                refundRequest
        );
    }
}
