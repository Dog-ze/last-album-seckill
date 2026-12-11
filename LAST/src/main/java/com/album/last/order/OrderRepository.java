package com.album.last.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Pageable;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<OrderEntity, Long> {
    Optional<OrderEntity> findByIdAndUserId(Long id, Long userId);

    Optional<OrderEntity> findByOrderNoAndUserId(String orderNo, Long userId);

    @Query("select coalesce(max(o.id), 0) from OrderEntity o")
    long findScanUpperBound();
    @Query("select o.id from OrderEntity o where o.status = :status and o.paymentDeadline <= :now and o.id > :afterId and o.id <= :upperId order by o.id")
    List<Long> findExpiredBatch(@Param("status") OrderStatus status, @Param("now") LocalDateTime now,
        @Param("afterId") long afterId, @Param("upperId") long upperId, Pageable pageable);

    interface PaymentReminderRow {
        Long getId();
        LocalDateTime getPaymentDeadline();
    }

    @Query("""
            select o.id as id, o.paymentDeadline as paymentDeadline from OrderEntity o
            where o.status = :status and o.paymentReminderSentAt is null
              and o.paymentDeadline > :windowStart and o.paymentDeadline <= :windowEnd
              and (o.paymentDeadline > :afterDeadline
                   or (o.paymentDeadline = :afterDeadline and o.id > :afterId))
            order by o.paymentDeadline, o.id
            """)
    List<PaymentReminderRow> findPaymentReminderBatch(
            @Param("status") OrderStatus status, @Param("windowStart") LocalDateTime windowStart,
            @Param("windowEnd") LocalDateTime windowEnd, @Param("afterDeadline") LocalDateTime afterDeadline,
            @Param("afterId") long afterId, Pageable pageable);

    /**
     * 找出已经超过付款时间的订单编号。
     *
     * 付款和超时关闭都通过此方法查询，
     * 防止两个操作同时修改同一笔订单。
     */
    @Query("select o.id from OrderEntity o where o.status = :status and o.paymentDeadline <= :now order by o.paymentDeadline, o.id")
    List<Long> findExpiredIds(@Param("status") OrderStatus status,
                              @Param("now") LocalDateTime now,
                              Pageable pageable);

    /**
     * 根据编号找到一张订单并锁住，方便安全地修改它。
     *
     * 付款和超时关闭都通过此方法查询，
     * 防止两个操作同时修改同一笔订单。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderEntity o where o.id = :orderId")
    Optional<OrderEntity> findByIdForUpdate(
            @Param("orderId") Long orderId
    );


    /**
     * 根据活动 ID 和用户 ID 查找订单。
     * @param activityId
     * @param userId
     * @return
     */
    Optional<OrderEntity> findByActivityIdAndUserId(Long activityId, Long userId);

    /**
     * 检查指定活动和用户是否已存在订单。
     * @param activityId
     * @param userId
     * @return
     */
    boolean existsByActivityIdAndUserIdAndStatusIn(
            Long activityId,
            Long userId,
            Collection<OrderStatus> statuses
    );

    /**
     * 根据用户 ID 查找订单，并按创建时间倒序排列。
     * @param userId
     * @return
     */
    List<OrderEntity> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<OrderEntity> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);
    List<OrderEntity> findByUserIdAndStatusInOrderByCreatedAtDesc(Long userId, Collection<OrderStatus> statuses, Pageable pageable);

    /**
     * 根据活动 ID 查找订单，并按创建时间倒序排列。
     * @param activityId
     * @return
     */
    List<OrderEntity> findByActivityIdOrderByCreatedAtDesc(Long activityId);
}
