package com.album.last.order.followup;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderFollowupTaskRepository extends JpaRepository<OrderFollowupTask, Long> {

    Optional<OrderFollowupTask> findBySourceOrderId(Long sourceOrderId);

    @Query("select t.id from OrderFollowupTask t where t.planningPending = true and (t.reviewRequired is null or t.reviewRequired = false) and t.nextRetryAt <= :now and not exists (select p.id from OrderFollowupTask p where p.targetOrderId = t.sourceOrderId and p.redisDone = false) order by t.id")
    List<Long> findPlanningIds(@Param("now") LocalDateTime now, Pageable pageable);

    /**
     * 查询指定订单的跟进任务。
     * @param targetOrderId
     * @return
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from OrderFollowupTask t where t.id = :id")
    Optional<OrderFollowupTask> findByIdForUpdate(@Param("id") Long id);

    /**
     * 检查指定订单是否已存在未完成的跟进任务。
     * @param targetOrderId
     * @return
     */
    boolean existsByTargetOrderIdAndRedisDoneFalse(Long targetOrderId);

    /**
     * 检查指定活动是否存在未完成的跟进任务，且目标订单 ID 为空。
     * @param activityId
     * @return
     */
    boolean existsByActivityIdAndTargetOrderIdIsNullAndRedisDoneFalse(Long activityId);

    /**
     * 检查指定活动和用户是否存在未完成的跟进任务。
     * @param activityId
     * @param userId
     * @return
     */
    @Query("""
            select count(t) > 0 from OrderFollowupTask t
            where t.activityId = :activityId and t.redisDone = false
              and (t.reviewRequired is null or t.reviewRequired = false)
              and (t.fromUserId = :userId or t.toUserId = :userId)
            """)
    boolean existsPendingQualification(@Param("activityId") Long activityId,
                                       @Param("userId") Long userId);

    /**
     * 查询所有已完成的跟进任务。
     * @return
     */
    @Query(value = """
            SELECT t.id
            FROM order_followup_task t
            WHERE t.completed = 0 AND t.next_retry_at <= :now
              AND (t.review_required IS NULL OR t.review_required = 0)
              AND (t.planning_pending IS NULL OR t.planning_pending = 0)
              AND NOT EXISTS (
                  SELECT 1 FROM order_followup_task p
                  WHERE p.target_order_id = t.source_order_id AND p.redis_done = 0
              )
            ORDER BY t.id
            """, nativeQuery = true)
    List<Long> findReadyIds(@Param("now") LocalDateTime now, Pageable pageable);
}
