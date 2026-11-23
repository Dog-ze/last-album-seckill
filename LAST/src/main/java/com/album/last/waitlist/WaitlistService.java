package com.album.last.waitlist;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.user.UserRole;
import com.album.last.waitlist.vo.WaitlistResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
@AllArgsConstructor
public class WaitlistService {

    private final WaitlistEntryRepository waitlistEntryRepository;
    private final ActivityRepository activityRepository;
    private final ActivityStockService activityStockService;
    private final OrderRepository orderRepository;
    private final OrderFollowupTaskRepository followupTasks;
    private final SeckillRequestRepository seckillRequests;

    /**
     * 加入候补。
     *
     * 仅当活动正在发售、Redis 库存为 0，
     * 且活动未维护、用户没有有效订单或正在进行的候补时才允许加入。
     */
    @Transactional
    public WaitlistResponse join(LoginUser loginUser, Long activityId) {
        checkFanRole(loginUser);

        ActivityEntity activity = activityRepository.findByIdForUpdate(activityId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "活动不存在"
                ));

        checkActivityCanJoinWaitlist(activity);

        if (followupTasks.existsByActivityIdAndTargetOrderIdIsNullAndRedisDoneFalse(activityId)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "库存正在释放，请稍后再试");
        }
        if (followupTasks.existsPendingQualification(activityId, loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "购买资格正在更新，请稍后再试");
        }

        if (seckillRequests.existsByActivityIdAndUserIdAndStatusIn(activityId, loginUser.getId(),
                List.of(SeckillRequestStatus.PROCESSING,
                        SeckillRequestStatus.COMPENSATING))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "抢购请求正在处理，请稍后再试");
        }

        if (activityStockService.getAvailableStock(activityId) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "当前仍有库存，请直接参与抢购"
            );
        }

        if (orderRepository.existsByActivityIdAndUserIdAndStatusIn(
                activityId, loginUser.getId(), List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID)
        )) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "你已有待付款或已付款订单，不能加入候补"
            );
        }

        if (waitlistEntryRepository.existsByActivityIdAndUserIdAndStatusIn(
                activityId, loginUser.getId(), List.of(WaitlistStatus.WAITING, WaitlistStatus.OFFERED)
        )) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "你正在本场活动候补中，不能重复加入"
            );
        }

        WaitlistEntryEntity entry = new WaitlistEntryEntity();
        entry.setActivityId(activityId);
        entry.setUserId(loginUser.getId());
        entry.setStatus(WaitlistStatus.WAITING);

        WaitlistEntryEntity savedEntry = waitlistEntryRepository.save(entry);

        return WaitlistResponse.from(savedEntry);
    }

    /**
     * 查询当前粉丝自己的候补记录。
     */
    @Transactional(readOnly = true)
    public List<WaitlistResponse> getMyWaitlist(LoginUser loginUser) {
        return waitlistEntryRepository
                .findByUserIdOrderByJoinedAtDesc(loginUser.getId())
                .stream()
                .map(WaitlistResponse::from)
                .toList();
    }

    /**
     * 主动退出正在等待的候补。
     *
     * 如果已经获得付款资格，需要取消对应的待付款订单，
     * 不能直接退出 WAITING 队列。
     */
    @Transactional
    public WaitlistResponse leave(LoginUser loginUser, Long activityId) {
        WaitlistEntryEntity entry = waitlistEntryRepository
                .findFirstByActivityIdAndUserIdAndStatusOrderByJoinedAtDesc(
                        activityId,
                        loginUser.getId(),
                        WaitlistStatus.WAITING
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "未找到正在等待的候补记录"
                ));

        entry.setStatus(WaitlistStatus.CANCELLED);
        entry.setCancelledAt(LocalDateTime.now());

        WaitlistEntryEntity savedEntry = waitlistEntryRepository.save(entry);

        return WaitlistResponse.from(savedEntry);
    }

    /**
     * 检查用户是否为粉丝角色。
     * @param loginUser
     */
    private void checkFanRole(LoginUser loginUser) {
        if (loginUser.getRole() != UserRole.FAN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "只有粉丝账号可以加入候补"
            );
        }
    }

    /**
     * 检查活动是否允许加入候补。
     * @param activity
     */
    private void checkActivityCanJoinWaitlist(ActivityEntity activity) {
        if (activity.isMaintenanceEnabled()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "活动维护中，暂时无法加入候补，请稍后再试"
            );
        }

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "活动暂未发布，不能加入候补"
            );
        }

        LocalDateTime now = LocalDateTime.now();

        if (now.isBefore(activity.getSaleStartTime())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "活动尚未开始，不能加入候补"
            );
        }

        if (!now.isBefore(activity.getSaleEndTime())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "活动已结束，不能加入候补"
            );
        }
    }
}
