package com.album.last.order.refund;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RefundRequestRepository extends JpaRepository<RefundRequestEntity, Long> {

    @Query(value = """
            select new com.album.last.order.refund.AdminRefundReviewItem(
                r.id, o.orderNo, r.fanId, r.merchantId, o.totalAmount, o.status,
                r.reason, r.appliedAt, r.expireAt, merchantDecision.note, merchantDecision.createdAt
            )
            from RefundRequestEntity r
            join OrderEntity o on o.id = r.orderId
            left join RefundRequestEventEntity merchantDecision
                on merchantDecision.refundRequestId = r.id and merchantDecision.eventKey = 'MERCHANT_REJECTED'
            where r.orderId = o.id and r.fanId = o.userId and r.merchantId = o.merchantId
              and r.status = com.album.last.order.refund.RefundRequestStatus.PLATFORM_REVIEW
            order by r.expireAt asc, r.id asc
            """, countQuery = """
            select count(r) from RefundRequestEntity r, OrderEntity o
            where r.orderId = o.id and r.fanId = o.userId and r.merchantId = o.merchantId
              and r.status = com.album.last.order.refund.RefundRequestStatus.PLATFORM_REVIEW
            """)
    Page<AdminRefundReviewItem> findPlatformReviewQueue(Pageable pageable);

    @Query(value = """
            select new com.album.last.order.refund.AdminRefundReviewHistoryItem(
                r.id, o.orderNo, r.fanId, r.merchantId, o.totalAmount, o.status,
                r.reason, r.appliedAt, r.status, r.decidedByUserId,
                reviewer.username, r.decidedAt, r.decisionReason, merchantDecision.note, merchantDecision.createdAt
            )
            from RefundRequestEntity r
            join OrderEntity o
              on o.id = r.orderId and o.userId = r.fanId and o.merchantId = r.merchantId
            left join UserEntity reviewer on reviewer.id = r.decidedByUserId
            left join RefundRequestEventEntity merchantDecision
                on merchantDecision.refundRequestId = r.id and merchantDecision.eventKey = 'MERCHANT_REJECTED'
            where r.decidedByType = com.album.last.order.refund.RefundActorType.ADMIN
              and r.status in (
                  com.album.last.order.refund.RefundRequestStatus.REFUNDED,
                  com.album.last.order.refund.RefundRequestStatus.PLATFORM_REJECTED
              )
              and (:orderNo = '' or o.orderNo = :orderNo)
            order by r.decidedAt desc, r.id desc
            """, countQuery = """
            select count(r)
            from RefundRequestEntity r
            join OrderEntity o
              on o.id = r.orderId and o.userId = r.fanId and o.merchantId = r.merchantId
            where r.decidedByType = com.album.last.order.refund.RefundActorType.ADMIN
              and r.status in (
                  com.album.last.order.refund.RefundRequestStatus.REFUNDED,
                  com.album.last.order.refund.RefundRequestStatus.PLATFORM_REJECTED
              )
              and (:orderNo = '' or o.orderNo = :orderNo)
            """)
    Page<AdminRefundReviewHistoryItem> findPlatformReviewHistory(
            @Param("orderNo") String orderNo, Pageable pageable
    );

    @Query("""
            select r.orderId from RefundRequestEntity r
            where r.id = :requestId and r.merchantId = :merchantId
            """)
    Optional<Long> findOrderIdForMerchantRequest(
            @Param("requestId") Long requestId, @Param("merchantId") Long merchantId
    );

    @Query(value = """
            select new com.album.last.order.refund.MerchantRefundResponse(
                r.id, o.id, o.orderNo, o.totalAmount, r.status, r.reason,
                r.decisionReason, r.appliedAt, r.decidedAt, r.remindedAt
            )
            from RefundRequestEntity r, OrderEntity o
            where r.orderId = o.id and r.merchantId = :merchantId
              and o.merchantId = :merchantId and r.fanId = o.userId
              and (:status is null or r.status = :status)
            order by case when r.status = com.album.last.order.refund.RefundRequestStatus.PENDING_MERCHANT
                               and r.remindedAt is not null then 0 else 1 end,
                     case when r.status = com.album.last.order.refund.RefundRequestStatus.PENDING_MERCHANT
                          then r.remindedAt else null end asc,
                     r.id desc
            """, countQuery = """
            select count(r)
            from RefundRequestEntity r, OrderEntity o
            where r.orderId = o.id and r.merchantId = :merchantId
              and o.merchantId = :merchantId and r.fanId = o.userId
              and (:status is null or r.status = :status)
            """)
    Page<MerchantRefundResponse> findMerchantRequests(
            @Param("merchantId") Long merchantId,
            @Param("status") RefundRequestStatus status,
            Pageable pageable
    );

    @Query("""
            select count(r) from RefundRequestEntity r, OrderEntity o
            where r.orderId = o.id and r.merchantId = :merchantId
              and o.merchantId = :merchantId and r.fanId = o.userId
              and r.status = com.album.last.order.refund.RefundRequestStatus.PENDING_MERCHANT
              and r.remindedAt is not null
            """)
    long countPendingReminders(@Param("merchantId") Long merchantId);

    Optional<RefundRequestEntity> findFirstByOrderIdOrderByIdDesc(Long orderId);

    Optional<RefundRequestEntity> findFirstByOrderIdAndStatusInOrderByIdDesc(
            Long orderId,
            Collection<RefundRequestStatus> statuses
    );

    @Query("select r.orderId from RefundRequestEntity r where r.id = :requestId")
    Optional<Long> findOrderIdForRequest(@Param("requestId") Long requestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RefundRequestEntity r where r.id = :requestId")
    Optional<RefundRequestEntity> findByIdForUpdate(@Param("requestId") Long requestId);

    @Query("""
            select r from RefundRequestEntity r
            where r.orderId in :orderIds
              and r.id = (
                  select max(candidate.id) from RefundRequestEntity candidate
                  where candidate.orderId = r.orderId
              )
            """)
    List<RefundRequestEntity> findLatestByOrderIds(@Param("orderIds") Collection<Long> orderIds);
}
