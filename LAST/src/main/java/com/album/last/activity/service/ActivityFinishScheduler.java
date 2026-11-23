package com.album.last.activity.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ActivityFinishScheduler {

    private final ActivityRepository activityRepository;

    /**
     * 每分钟检查一次已发布活动。
     * 到达结束时间后，自动将其改为“已结束”。
     */
    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void finishExpiredActivities() {
        // Conditional update is idempotent across instances and cannot overwrite other activity fields.
        activityRepository.finishExpired(ActivityStatus.PUBLISHED, ActivityStatus.FINISHED, LocalDateTime.now());
    }
}