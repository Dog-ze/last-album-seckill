package com.album.last.activity;

import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ActivityRepository extends JpaRepository<ActivityEntity, Long> {

    /** Buyers share this lock; maintenance and other writers retain exclusive access.
     * NOWAIT avoids putting admission requests behind a slow administrative writer. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @org.springframework.data.jpa.repository.QueryHints(
            @jakarta.persistence.QueryHint(name = "jakarta.persistence.lock.timeout", value = "0"))
    @Query("select a from ActivityEntity a where a.id = :id")
    Optional<ActivityEntity> findByIdForReservation(@Param("id") Long id);

    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ActivityEntity a set a.status = :finished where a.status = :published and a.saleEndTime <= :now")
    int finishExpired(@Param("published") ActivityStatus published, @Param("finished") ActivityStatus finished,
                      @Param("now") LocalDateTime now);

    /**
     * 查询活动并加锁。
     *
     * 付款和超时关闭都通过此方法查询，
     * 防止两个操作同时修改同一场活动。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from ActivityEntity a where a.id = :id")
    Optional<ActivityEntity> findByIdForUpdate(@Param("id") Long id);

    /**
     * 根据商户 ID 查找活动，并按创建时间倒序排列。
     */
    List<ActivityEntity> findByMerchantIdOrderByCreatedAtDesc(Long merchantId);

    /**
     * 按活动状态查询，并按创建时间升序排列。
     */
    List<ActivityEntity> findByStatusOrderByCreatedAtAsc(ActivityStatus status);

    /**
     * 查询最新发布的一场活动。
     * 第一版只展示一场活动。
     */
    Optional<ActivityEntity> findFirstByStatusOrderByPublishedAtDesc(
            ActivityStatus status
    );

    /**
     * 查询最新发布的一场活动，且活动未结束。
     * 第一版只展示一场活动。
     */
    Optional<ActivityEntity> findFirstByStatusAndSaleEndTimeAfterOrderByPublishedAtDesc(
            ActivityStatus status,
            LocalDateTime saleEndTime
    );

    /**
     * 查询已结束的活动。
     */
    List<ActivityEntity> findByStatusAndSaleEndTimeLessThanEqual(
            ActivityStatus status,
            LocalDateTime saleEndTime
    );

    /**
     * 检查某张专辑是否已关联活动。
     */
    boolean existsByAlbumId(Long albumId);
    boolean existsByAlbumIdAndStatusNotIn(Long albumId, java.util.Collection<ActivityStatus> statuses);
    List<ActivityEntity> findByStatusOrderByCreatedAtAsc(ActivityStatus status, org.springframework.data.domain.Pageable pageable);
    List<ActivityEntity> findByMerchantIdOrderByCreatedAtDesc(Long merchantId, org.springframework.data.domain.Pageable pageable);
}
