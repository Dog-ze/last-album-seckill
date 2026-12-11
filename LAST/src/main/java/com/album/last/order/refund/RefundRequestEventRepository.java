package com.album.last.order.refund;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RefundRequestEventRepository extends JpaRepository<RefundRequestEventEntity, Long> {

    List<RefundRequestEventEntity> findAllByRefundRequestIdOrderByIdAsc(Long refundRequestId);
}
