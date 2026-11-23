package com.album.last.waitlist;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WaitlistEntryRepository
        extends JpaRepository<WaitlistEntryEntity, Long> {

    /**
     * 根据活动 ID 和用户 ID 查找候补记录。
     */
    Optional<WaitlistEntryEntity> findByActivityIdAndUserId(
            Long activityId,
            Long userId
    );

    /**
     * 检查指定活动和用户是否已存在候补记录。
     */
    boolean existsByActivityIdAndUserIdAndStatusIn(
            Long activityId,
            Long userId,
            Collection<WaitlistStatus> statuses
    );

    /**
     * 根据用户 ID 查找候补记录，并按加入时间倒序排列。
     */
    List<WaitlistEntryEntity> findByUserIdOrderByJoinedAtDesc(
            Long userId
    );

    /**
     * 查找某个用户当前正在等待的候补记录并加锁。
     *
     * 退出候补时使用，避免与递补操作同时修改同一条记录。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<WaitlistEntryEntity>
    findFirstByActivityIdAndUserIdAndStatusOrderByJoinedAtDesc(
            Long activityId,
            Long userId,
            WaitlistStatus status
    );

    /**
     * 查找活动中最早进入候补队列的用户并加锁。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<WaitlistEntryEntity>
    findFirstByActivityIdAndStatusOrderByJoinedAtAsc(
            Long activityId,
            WaitlistStatus status
    );

    /**
     * 根据订单 ID 查找候补记录。
     */
    Optional<WaitlistEntryEntity> findByOrderId(Long orderId);
}