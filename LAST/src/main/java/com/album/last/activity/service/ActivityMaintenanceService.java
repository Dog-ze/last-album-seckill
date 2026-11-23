package com.album.last.activity.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.auth.LoginUser;
import com.album.last.user.UserRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class ActivityMaintenanceService {

    private final ActivityRepository activityRepository;

    @Transactional(readOnly = true)
    public MaintenanceResponse get(LoginUser loginUser, Long activityId) {
        checkAdmin(loginUser);
        checkActivityId(activityId);
        ActivityEntity activity = activityRepository.findById(activityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));
        return toResponse(activity);
    }

    /**
     * 只修改维护字段，不修改活动状态、库存或订单。
     * 开启维护前已通过资格检查的请求及已有订单流程仍可继续执行。
     */
    @Transactional
    public MaintenanceResponse update(LoginUser loginUser, Long activityId,
                                      boolean enabled, String reason) {
        checkAdmin(loginUser);
        checkActivityId(activityId);
        String normalizedReason = normalizeReason(enabled, reason);
        ActivityEntity activity = activityRepository.findByIdForUpdate(activityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));
        activity.setMaintenanceEnabled(enabled);
        activity.setMaintenanceReason(normalizedReason);
        activity.setMaintenanceUpdatedAt(LocalDateTime.now());
        activity.setMaintenanceUpdatedBy(loginUser.getId());
        ActivityEntity saved = activityRepository.save(activity);
        log.info("活动维护开关已更新，activityId={}, enabled={}, adminId={}",
                activityId, enabled, loginUser.getId());
        return toResponse(saved);
    }

    private String normalizeReason(boolean enabled, String reason) {
        if (!enabled) return null;
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "开启维护时请填写原因");
        }
        String normalized = reason.strip();
        if (normalized.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "维护原因不能超过500字");
        }
        return normalized;
    }

    private void checkAdmin(LoginUser loginUser) {
        if (loginUser == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        if (loginUser.getRole() != UserRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有管理员可以操作活动维护");
        }
    }

    private void checkActivityId(Long activityId) {
        if (activityId == null || activityId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "活动编号必须大于0");
        }
    }

    private MaintenanceResponse toResponse(ActivityEntity activity) {
        return new MaintenanceResponse(activity.getId(), activity.getName(), activity.getStatus(),
                activity.isMaintenanceEnabled(), activity.getMaintenanceReason(),
                activity.getMaintenanceUpdatedAt(), activity.getMaintenanceUpdatedBy());
    }

    public record MaintenanceResponse(Long activityId, String activityName, ActivityStatus activityStatus,
                                      boolean maintenanceEnabled, String maintenanceReason,
                                      LocalDateTime maintenanceUpdatedAt, Long maintenanceUpdatedBy) {
    }
}
