package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundActorType;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestEventEntity;
import com.album.last.order.refund.RefundRequestEventRepository;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.refund.RefundRequestResponse;
import com.album.last.order.refund.RefundRequestStatus;
import com.album.last.user.UserRole;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

@Service
@RequiredArgsConstructor
public class RefundRequestService {

    private static final List<RefundRequestStatus> ACTIVE_STATUSES = Arrays.stream(RefundRequestStatus.values())
            .filter(RefundRequestStatus::blocksNewRequest)
            .toList();

    private final OrderRepository orderRepository;
    private final ActivityRepository activityRepository;
    private final RefundRequestRepository refundRequestRepository;
    private final RefundRequestEventRepository refundRequestEventRepository;

    @Transactional
    public RefundRequestResponse submit(LoginUser loginUser, Long orderId, String reason) {
        if (loginUser == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        if (loginUser.getRole() != UserRole.FAN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有粉丝可以申请退款");
        }

        String normalizedReason = reason == null ? "" : reason.strip();
        if (normalizedReason.isEmpty() || normalizedReason.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "退款理由须为 1 至 200 个字符");
        }

        // Serialize submissions of the same order before reading its existing requests.
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在"));
        if (!order.getUserId().equals(loginUser.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "不能申请其他用户订单的退款");
        }

        var existing = refundRequestRepository
                .findFirstByOrderIdAndStatusInOrderByIdDesc(orderId, ACTIVE_STATUSES);
        if (existing.isPresent()) {
            return RefundRequestResponse.from(existing.get());
        }

        if (order.getStatus() != OrderStatus.PAID) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "只有已付款订单可以申请退款");
        }

        ActivityEntity activity = activityRepository.findByIdForUpdate(order.getActivityId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "订单对应的活动不存在"));
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        String rejectionReason = RefundApplicationWindow.rejectionReason(activity, now);
        if (rejectionReason != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, rejectionReason);
        }

        RefundRequestEntity request = new RefundRequestEntity();
        request.setOrderId(order.getId());
        request.setFanId(order.getUserId());
        request.setMerchantId(order.getMerchantId());
        request.setReason(normalizedReason);
        request.setAppliedAt(now);
        request.setRemindAfter(now.plusHours(24));
        request.setExpireAt(now.plusHours(72));
        RefundRequestEntity saved = refundRequestRepository.save(request);

        RefundRequestEventEntity event = new RefundRequestEventEntity();
        event.setRefundRequestId(saved.getId());
        event.setEventType(RefundRequestEventEntity.EventType.SUBMITTED);
        event.setEventKey(event.getEventType().name());
        event.setActorType(RefundActorType.FAN);
        event.setActorUserId(loginUser.getId());
        event.setCreatedAt(now);
        refundRequestEventRepository.save(event);

        return RefundRequestResponse.from(saved);
    }
}
