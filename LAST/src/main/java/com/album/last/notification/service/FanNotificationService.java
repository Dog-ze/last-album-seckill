package com.album.last.notification.service;

import com.album.last.auth.LoginUser;
import com.album.last.notification.NotificationEntity;
import com.album.last.notification.NotificationType;
import com.album.last.user.UserRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class FanNotificationService {

    private static final int MAX_PAGE_SIZE = 100;

    private final EntityManager entityManager;

    /**
     * 分页查询当前粉丝自己的通知。
     *
     * @param loginUser 当前登录用户
     * @param unreadOnly 是否只查询未读通知
     * @param page 页码，从 0 开始
     * @param size 每页数量
     */
    @Transactional(readOnly = true)
    public NotificationPage listMyNotifications(
            LoginUser loginUser,
            boolean unreadOnly,
            int page,
            int size
    ) {
        Long userId = requireFan(loginUser);

        validatePage(page, size);

        String unreadCondition = unreadOnly
                ? " and n.readAt is null"
                : "";

        TypedQuery<Long> countQuery = entityManager.createQuery(
                "select count(n) "
                        + "from NotificationEntity n "
                        + "where n.userId = :userId"
                        + unreadCondition,
                Long.class
        );

        countQuery.setParameter("userId", userId);

        long total = countQuery.getSingleResult();

        TypedQuery<NotificationEntity> query = entityManager.createQuery(
                "select n "
                        + "from NotificationEntity n "
                        + "where n.userId = :userId"
                        + unreadCondition
                        + " order by n.createdAt desc, n.id desc",
                NotificationEntity.class
        );

        query.setParameter("userId", userId);

        List<NotificationItem> items = query
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList()
                .stream()
                .map(NotificationItem::from)
                .toList();

        return new NotificationPage(
                items,
                page,
                size,
                total
        );
    }

    /**
     * 查询当前粉丝的未读通知数量。
     */
    @Transactional(readOnly = true)
    public UnreadCount countMyUnreadNotifications(
            LoginUser loginUser
    ) {
        Long userId = requireFan(loginUser);

        Long count = entityManager.createQuery(
                        """
                        select count(n)
                        from NotificationEntity n
                        where n.userId = :userId
                          and n.readAt is null
                        """,
                        Long.class
                )
                .setParameter("userId", userId)
                .getSingleResult();

        return new UnreadCount(count);
    }

    /** 将当前粉丝的全部未读通知标记为已读。 */
    @Transactional
    public int markAllMyNotificationsRead(LoginUser loginUser) {
        Long userId = requireFan(loginUser);
        return entityManager.createQuery("""
                update NotificationEntity n
                set n.readAt = :readAt
                where n.userId = :userId and n.readAt is null
                """)
                .setParameter("readAt", LocalDateTime.now())
                .setParameter("userId", userId)
                .executeUpdate();
    }

    /** 同一事务中标记当前粉丝的系统通知和商家消息。 */
    @Transactional
    public ReadAllResult markAllMessagesRead(LoginUser loginUser) {
        Long userId = requireFan(loginUser);
        int notificationCount = markAllMyNotificationsRead(loginUser);
        int supportMessageCount = entityManager.createQuery("""
                update SupportMessage m
                set m.read = true
                where m.read = false
                  and m.senderRole = 'MERCHANT'
                  and m.conversationId in (
                      select c.id from SupportConversation c where c.fanId = :userId
                  )
                """)
                .setParameter("userId", userId)
                .executeUpdate();
        return new ReadAllResult(notificationCount, supportMessageCount);
    }

    public record ReadAllResult(int notificationCount, int supportMessageCount) { }

    /**
     * 将当前粉丝自己的通知标记为已读。
     *
     * 多次调用时，如果已经读过，保留第一次阅读时间。
     */
    @Transactional
    public void markMyNotificationRead(
            LoginUser loginUser,
            Long notificationId
    ) {
        Long userId = requireFan(loginUser);

        if (notificationId == null || notificationId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "通知编号不正确"
            );
        }

        LocalDateTime now = LocalDateTime.now();

        /*
         * 更新时同时限制通知 ID、所属用户和未读状态。
         *
         * 这样只能修改自己的通知，重复调用也不会覆盖原阅读时间。
         */
        int updated = entityManager.createQuery(
                        """
                        update NotificationEntity n
                        set n.readAt = :readAt
                        where n.id = :notificationId
                          and n.userId = :userId
                          and n.readAt is null
                        """
                )
                .setParameter("readAt", now)
                .setParameter("notificationId", notificationId)
                .setParameter("userId", userId)
                .executeUpdate();

        if (updated > 0) {
            return;
        }

        /*
         * 没有更新到数据时，判断是否属于“自己的已读通知”。
         *
         * 如果是，按成功处理，保证重复调用不会报错；
         * 如果不是，统一返回 404，避免泄露其他用户的通知。
         */
        Long ownNotificationCount = entityManager.createQuery(
                        """
                        select count(n)
                        from NotificationEntity n
                        where n.id = :notificationId
                          and n.userId = :userId
                        """,
                        Long.class
                )
                .setParameter("notificationId", notificationId)
                .setParameter("userId", userId)
                .getSingleResult();

        if (ownNotificationCount == 0) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "通知不存在"
            );
        }
    }

    /**
     * 校验当前用户是否为粉丝，并返回用户 ID。
     */
    private Long requireFan(LoginUser loginUser) {
        if (loginUser == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        if (loginUser.getRole() != UserRole.FAN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "只有粉丝账号可以查看消息"
            );
        }

        return loginUser.getId();
    }

    /**
     * 校验分页参数。
     */
    private void validatePage(int page, int size) {
        if (page < 0
                || size < 1
                || size > MAX_PAGE_SIZE
                || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "分页参数不正确"
            );
        }
    }

    /**
     * 通知列表分页结果。
     */
    public record NotificationPage(
            List<NotificationItem> items,
            int page,
            int size,
            long total
    ) {
    }

    /**
     * 返回给粉丝端的一条通知。
     *
     * 不返回 userId，用户身份由登录状态决定。
     */
    public record NotificationItem(
            Long id,
            NotificationType type,
            String title,
            String content,
            LocalDateTime createdAt,
            LocalDateTime readAt,
            boolean read
    ) {
        public static NotificationItem from(
                NotificationEntity notification
        ) {
            return new NotificationItem(
                    notification.getId(),
                    notification.getType(),
                    notification.getTitle(),
                    notification.getContent(),
                    notification.getCreatedAt(),
                    notification.getReadAt(),
                    notification.getReadAt() != null
            );
        }
    }

    /**
     * 未读通知数量。
     */
    public record UnreadCount(
            long count
    ) {
    }
}
