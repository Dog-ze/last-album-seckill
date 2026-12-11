package com.album.last.support;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SupportMessageRepository
        extends JpaRepository<SupportMessage, Long> {

    /**
     * 查询会话消息，按消息 ID 正序排列。
     */
    Page<SupportMessage> findByConversationIdOrderByIdAsc(
            Long conversationId,
            Pageable pageable
    );

    /**
     * 查询一个会话中，对方发来的未读消息数量。
     */
    long countByConversationIdAndSenderRoleAndReadFalse(
            Long conversationId,
            String senderRole
    );

    /**
     * 查询粉丝收到的未读客服消息总数。
     */
    @Query("""
            select count(m)
            from SupportMessage m, SupportConversation c
            where m.conversationId = c.id
              and c.fanId = :fanId
              and m.senderRole = 'MERCHANT'
              and m.read = false
            """)
    long countUnreadForFan(
            @Param("fanId") Long fanId
    );

    interface OrderUnreadCount {
        Long getOrderId();
        Long getUnreadCount();
    }

    @Query("""
            select c.orderId as orderId, count(m.id) as unreadCount
            from SupportMessage m, SupportConversation c, OrderEntity o
            where m.conversationId = c.id
              and o.id = c.orderId and o.userId = :fanId and c.fanId = :fanId
              and c.orderId in :orderIds
              and m.senderRole = 'MERCHANT' and m.read = false
            group by c.orderId
            """)
    List<OrderUnreadCount> countUnreadByOrderIds(@Param("fanId") Long fanId,
            @Param("orderIds") Collection<Long> orderIds);

    /** 粉丝的商家消息，按最新消息排序。 */
    @Query(value = """
            select m, c.orderId from SupportMessage m, SupportConversation c
            where m.conversationId = c.id and c.fanId = :fanId
              and m.senderRole = 'MERCHANT' and (:unreadOnly = false or m.read = false)
            order by m.id desc
            """, countQuery = """
            select count(m) from SupportMessage m, SupportConversation c
            where m.conversationId = c.id and c.fanId = :fanId
              and m.senderRole = 'MERCHANT' and (:unreadOnly = false or m.read = false)
            """)
    Page<Object[]> findMerchantMessagesForFan(@Param("fanId") Long fanId,
            @Param("unreadOnly") boolean unreadOnly, Pageable pageable);

    /**
     * 查询商家收到的未读客服消息总数。
     */
    @Query("""
            select count(m)
            from SupportMessage m, SupportConversation c, OrderEntity o
            where m.conversationId = c.id
              and c.orderId = o.id
              and o.merchantId = :merchantId
              and m.senderRole = 'FAN'
              and m.read = false
            """)
    long countUnreadForMerchant(
            @Param("merchantId") Long merchantId
    );

    /**
     * 将指定消息 ID 及之前，对方发送的消息标记为已读。
     *
     * 使用消息 ID 作为上限，避免用户查看消息期间，
     * 刚到达但尚未看到的新消息也被标记为已读。
     */
    @Modifying
    @Query("""
            update SupportMessage m
            set m.read = true
            where m.conversationId = :conversationId
              and m.senderRole = :senderRole
              and m.read = false
              and m.id <= :lastMessageId
            """)
    int markAsRead(
            @Param("conversationId") Long conversationId,
            @Param("senderRole") String senderRole,
            @Param("lastMessageId") Long lastMessageId
    );
}
