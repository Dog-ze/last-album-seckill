package com.album.last.order.seckill;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Collection;
import java.util.Optional;

public interface SeckillRequestRepository
        extends JpaRepository<SeckillRequestEntity, Long> {

    /** Only for a new attempt known not to have reserved anything in Redis. */
    @org.springframework.transaction.annotation.Transactional(timeout = 2)
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.QueryHints(
            @jakarta.persistence.QueryHint(name = "jakarta.persistence.query.timeout", value = "1000"))
    @Query("update SeckillRequestEntity r set r.status = :failed, r.failureReason = :reason, r.reviewRequired = false, r.updatedAt = :now "
            + "where r.requestId = :requestId and r.status = :processing and r.reservationTracked = true "
            + "and (r.reservationConfirmed = false or r.reservationConfirmed is null) and r.orderId is null")
    int rejectUnreserved(@Param("requestId") String requestId,
            @Param("processing") SeckillRequestStatus processing, @Param("failed") SeckillRequestStatus failed,
            @Param("reason") String reason, @Param("now") java.time.LocalDateTime now);

    Optional<SeckillRequestEntity> findFirstByActivityIdAndUserIdAndStatusInAndReviewRequiredTrueOrderByIdAsc(
            Long activityId, Long userId, Collection<SeckillRequestStatus> statuses);

    /**
     * 根据请求 ID 查找秒杀请求实体。
     * @param requestId
     * @return
     */
    Optional<SeckillRequestEntity> findByRequestId(String requestId);

    /** 串行处理同一抢购请求的消息，防止重复建单或重复补偿库存。 */
    @org.springframework.data.jpa.repository.QueryHints(@jakarta.persistence.QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from SeckillRequestEntity r where r.requestId = :requestId")
    Optional<SeckillRequestEntity> findByRequestIdForUpdate(@Param("requestId") String requestId);

    /**
     * 根据活动 ID 和用户 ID 查找秒杀请求实体。
     * @param activityId
     * @param userId
     * @return
     */
    Optional<SeckillRequestEntity> findByActivityIdAndUserId(
            Long activityId,
            Long userId
    );

    /**
     * 检查指定活动和用户是否已存在秒杀请求。
     * @param activityId
     * @param userId
     * @param statuses
     * @return
     */
    boolean existsByActivityIdAndUserIdAndStatusIn(
            Long activityId,
            Long userId,
            Collection<SeckillRequestStatus> statuses
    );

    @Query("select coalesce(max(r.id), 0) from SeckillRequestEntity r")
    long findScanUpperBound();

    // Commit the reservation acknowledgement before publishing an order message.
    // A cleanup decision wins if it has already changed PROCESSING to COMPENSATING/FAILED.
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update SeckillRequestEntity r set r.reservationConfirmed = true, r.updatedAt = :now "
            + "where r.requestId = :requestId and r.status = :status and r.reservationTracked = true")
    int confirmReservation(@Param("requestId") String requestId,
                           @Param("status") SeckillRequestStatus status,
                           @Param("now") java.time.LocalDateTime now);

    @Query("select r from SeckillRequestEntity r where r.status in :statuses and r.updatedAt < :cutoff "
            + "and (r.reviewRequired is null or r.reviewRequired = false) and (r.recoveryAfter is null or r.recoveryAfter <= CURRENT_TIMESTAMP) and r.id > :afterId and r.id <= :upperId order by r.id")
    java.util.List<SeckillRequestEntity> findCleanupBatch(
            @Param("statuses") Collection<SeckillRequestStatus> statuses,
            @Param("cutoff") java.time.LocalDateTime cutoff,
            @Param("afterId") long afterId, @Param("upperId") long upperId,
            org.springframework.data.domain.Pageable pageable);
}
