package com.album.last.support;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SupportConversationRepository
        extends JpaRepository<SupportConversation, Long> {

    /**
     * 根据订单查询客服会话。
     */
    Optional<SupportConversation> findByOrderId(Long orderId);

    /**
     * 查询当前粉丝自己的客服会话。
     */
    Page<SupportConversation> findByFanIdOrderByIdDesc(
            Long fanId,
            Pageable pageable
    );

    /**
     * 查询指定商家的订单客服会话。
     *
     * 会话通过 orderId 关联订单，
     * 再通过订单中的 merchantId 确定所属商家。
     */
    @Query("""
            select c
            from SupportConversation c, OrderEntity o
            where c.orderId = o.id
              and o.merchantId = :merchantId
            order by c.id desc
            """)
    Page<SupportConversation> findMerchantConversations(
            @Param("merchantId") Long merchantId,
            Pageable pageable
    );
}