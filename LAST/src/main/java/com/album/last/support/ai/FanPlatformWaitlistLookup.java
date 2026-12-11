package com.album.last.support.ai;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.auth.LoginUser;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistService;
import com.album.last.waitlist.WaitlistStatus;
import com.album.last.waitlist.vo.WaitlistResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FanPlatformWaitlistLookup {

    private static final int MAX_RECORDS_IN_REPLY = 5;

    private final JdbcTemplate jdbc;
    private final WaitlistService waitlistService;
    private final ActivityRepository activities;

    record WaitlistSummary(int total, boolean hasWaiting, List<WaitlistItem> items) {}

    record WaitlistItem(long activityId, String activityName, WaitlistStatus status) {}

    @Transactional(readOnly = true)
    public Optional<WaitlistSummary> findWaitlist(long conversationId) {
        var fanId = jdbc.query("""
                        SELECT fan_id FROM fan_platform_conversation WHERE id = ?
                        """, (row, index) -> row.getLong("fan_id"), conversationId)
                .stream().findFirst();
        if (fanId.isEmpty()) {
            return Optional.empty();
        }

        // The persisted conversation supplies the fan identity for the background task.
        LoginUser fan = new LoginUser(fanId.get(), null, UserRole.FAN);
        List<WaitlistResponse> records = waitlistService.getMyWaitlist(fan);
        if (records.isEmpty()) {
            return Optional.of(new WaitlistSummary(0, false, List.of()));
        }

        List<WaitlistResponse> shown = records.stream().limit(MAX_RECORDS_IN_REPLY).toList();
        List<Long> activityIds = shown.stream().map(WaitlistResponse::getActivityId).distinct().toList();
        var activityById = activities.findAllById(activityIds).stream()
                .collect(Collectors.toMap(ActivityEntity::getId, Function.identity()));

        List<WaitlistItem> items = shown.stream()
                .map(record -> {
                    ActivityEntity activity = activityById.get(record.getActivityId());
                    return new WaitlistItem(record.getActivityId(),
                            activity == null ? null : activity.getName(), record.getStatus());
                })
                .toList();
        boolean hasWaiting = records.stream().anyMatch(record -> record.getStatus() == WaitlistStatus.WAITING);
        return Optional.of(new WaitlistSummary(records.size(), hasWaiting, items));
    }
}
