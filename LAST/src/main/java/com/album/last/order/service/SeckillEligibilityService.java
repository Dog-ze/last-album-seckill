package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
@AllArgsConstructor
public class SeckillEligibilityService {

    private final ActivityRepository activityRepository;
    private final OrderRepository orderRepository;
    private final SeckillRequestRepository seckillRequestRepository;
    private final WaitlistEntryRepository waitlistEntryRepository;
    private final OrderFollowupTaskRepository followupTasks;

    /**
     * 检查当前粉丝是否具有参与本场抢购的资格。
     *
     * 通过后返回活动实体。
     * 本方法不扣库存、不建订单、不写消息队列。
     */
    // Finish all eligibility reads and release their connection before the
    // request persistence and Redis reservation transactions start.
    @org.springframework.transaction.annotation.Transactional(readOnly = true, timeout = 5)
    public ActivityEntity check(LoginUser loginUser, Long activityId) {
        checkFanRole(loginUser);

        ActivityEntity activity = activityRepository
                .findById(activityId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "活动不存在"
                ));

        checkMaintenance(activity);
        checkActivityStatus(activity);
        checkSaleTime(activity);
        checkActiveOrder(loginUser.getId(), activityId);
        checkActiveWaitlist(loginUser.getId(), activityId);
        checkProcessingRequest(loginUser.getId(), activityId);
        if (followupTasks.existsPendingQualification(activityId, loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "购买资格正在更新，请稍后再试");
        }

        return activity;
    }

    private void checkMaintenance(ActivityEntity activity) {
        if (activity.isMaintenanceEnabled()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "活动维护中，暂时无法抢购，请稍后再试"
            );
        }
    }

    private void checkFanRole(LoginUser loginUser) {
        if (loginUser.getRole() != UserRole.FAN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "只有粉丝账号可以参与抢购"
            );
        }
    }

    private void checkActivityStatus(ActivityEntity activity) {
        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "活动暂未发布"
            );
        }
    }

    private void checkSaleTime(ActivityEntity activity) {
        LocalDateTime now = LocalDateTime.now();

        if (now.isBefore(activity.getSaleStartTime())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "抢购尚未开始"
            );
        }

        if (!now.isBefore(activity.getSaleEndTime())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "抢购已结束"
            );
        }
    }

    private void checkActiveOrder(Long userId, Long activityId) {
        if (orderRepository.existsByActivityIdAndUserIdAndStatusIn(
                activityId, userId, List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID)
        )) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "你已有待付款或已付款订单，不能重复抢购"
            );
        }
    }

    private void checkActiveWaitlist(Long userId, Long activityId) {
        if (waitlistEntryRepository.existsByActivityIdAndUserIdAndStatusIn(
                activityId, userId, List.of(WaitlistStatus.WAITING, WaitlistStatus.OFFERED)
        )) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "你正在候补或已获得付款资格，不能重复抢购"
            );
        }
    }

    private void checkProcessingRequest(Long userId, Long activityId) {
        var review = seckillRequestRepository.findFirstByActivityIdAndUserIdAndStatusInAndReviewRequiredTrueOrderByIdAsc(
                activityId, userId, List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING));
        if (review.isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "旧购买请求需要管理员核对结案，请提供请求编号：" + review.get().getRequestId());
        if (seckillRequestRepository.existsByActivityIdAndUserIdAndStatusIn(
                activityId, userId, List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING)
        )) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "你已提交本场抢购请求，请等待处理结果"
            );
        }
    }
}
