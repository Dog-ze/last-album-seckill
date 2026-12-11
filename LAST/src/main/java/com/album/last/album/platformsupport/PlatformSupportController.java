package com.album.last.album.platformsupport;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.user.UserRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/platform-support")
@RequiredArgsConstructor
public class PlatformSupportController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Pattern CLIENT_MESSAGE_ID = Pattern.compile("[0-9a-f]{32}");

    private final EntityManager entityManager;

    private final MerchantRepository merchantRepository;
    private final JdbcTemplate jdbc;

    /**
     * 商家获取自己的平台会话。
     *
     * 第一次访问时创建会话，以后返回已有会话。
     */
    @PostMapping("/conversation")
    @Transactional
    public ApiResponse<ConversationResponse> getOrCreateConversation(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        requireRole(loginUser, UserRole.MERCHANT);

        MerchantEntity merchant = findMerchant(loginUser);

        /*
         * 对商家记录加锁，避免同一个商家同时创建两个会话。
         */
        entityManager.lock(merchant, LockModeType.PESSIMISTIC_WRITE);

        List<PlatformConversation> existing = entityManager.createQuery(
                        """
                        select c
                        from PlatformConversation c
                        where c.merchantId = :merchantId
                        """,
                        PlatformConversation.class
                )
                .setParameter("merchantId", merchant.getId())
                .setMaxResults(1)
                .getResultList();

        PlatformConversation conversation;

        if (existing.isEmpty()) {
            conversation = new PlatformConversation();
            conversation.setMerchantId(merchant.getId());

            entityManager.persist(conversation);
            entityManager.flush();
        } else {
            conversation = existing.get(0);
        }

        return ApiResponse.success(
                "会话获取成功",
                toConversationResponse(
                        conversation,
                        merchant.getMerchantName(),
                        UserRole.MERCHANT
                )
        );
    }

    /**
     * 管理员分页查看商家会话。
     */
    @GetMapping("/conversations")
    @Transactional(readOnly = true)
    public ApiResponse<PageResponse<ConversationResponse>> listConversations(
            @AuthenticationPrincipal LoginUser loginUser,

            @RequestParam(name = "page", defaultValue = "0")
            int page,

            @RequestParam(name = "size", defaultValue = "20")
            int size
    ) {
        requireRole(loginUser, UserRole.ADMIN);
        validatePage(page, size);

        long total = entityManager.createQuery(
                        "select count(c) from PlatformConversation c",
                        Long.class
                )
                .getSingleResult();

        List<Object[]> rows = entityManager.createQuery(
                        """
                        select c, m.merchantName
                        from PlatformConversation c
                        left join MerchantEntity m on m.id = c.merchantId
                        order by c.id desc
                        """,
                        Object[].class
                )
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList();

        List<ConversationResponse> items = rows.stream()
                .map(row -> toConversationResponse(
                        (PlatformConversation) row[0],
                        (String) row[1],
                        UserRole.ADMIN
                ))
                .toList();

        return ApiResponse.success(
                new PageResponse<>(items, page, size, total)
        );
    }

    /**
     * 分页查看指定会话的消息。
     *
     * 消息按 ID 倒序返回：最新消息在前。
     * page=0 表示最新的一页。
     */
    @GetMapping("/conversations/{conversationId}/messages")
    @Transactional(readOnly = true)
    public ApiResponse<PageResponse<MessageResponse>> listMessages(
            @AuthenticationPrincipal LoginUser loginUser,

            @PathVariable Long conversationId,

            @RequestParam(name = "page", defaultValue = "0")
            int page,

            @RequestParam(name = "size", defaultValue = "20")
            int size
    ) {
        validatePage(page, size);

        PlatformConversation conversation = findAccessibleConversation(
                loginUser,
                conversationId
        );

        long total = entityManager.createQuery(
                        """
                        select count(m)
                        from PlatformMessage m
                        where m.conversationId = :conversationId
                        """,
                        Long.class
                )
                .setParameter("conversationId", conversation.getId())
                .getSingleResult();

        List<MessageResponse> items = entityManager.createQuery(
                        """
                        select m
                        from PlatformMessage m
                        where m.conversationId = :conversationId
                        order by m.id desc
                        """,
                        PlatformMessage.class
                )
                .setParameter("conversationId", conversation.getId())
                .setFirstResult(page * size)
                .setMaxResults(size)
                .getResultList()
                .stream()
                .map(this::toMessageResponse)
                .toList();

        return ApiResponse.success(
                new PageResponse<>(items, page, size, total)
        );
    }

    /**
     * 商家或管理员发送消息。
     */
    @PostMapping("/conversations/{conversationId}/messages")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApiResponse<MessageResponse> sendMessage(
            @AuthenticationPrincipal LoginUser loginUser,

            @PathVariable Long conversationId,

            @RequestBody SendMessageRequest request
    ) {
        PlatformConversation conversation = findAccessibleConversation(
                loginUser,
                conversationId
        );

        if (request == null
                || request.content() == null
                || request.content().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "消息内容不能为空"
            );
        }

        String content = request.content().trim();

        if (content.length() > 1000) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "消息内容不能超过 1000 个字符"
            );
        }

        PlatformMessage message = new PlatformMessage();

        message.setConversationId(conversation.getId());
        message.setSenderId(loginUser.getId());
        message.setSenderRole(loginUser.getRole().name());
        message.setContent(content);
        message.setClientMessageId(normalizeClientMessageId(request.clientMessageId()));
        message.setRead(false);

        if (message.getClientMessageId() == null) {
            entityManager.persist(message);
            entityManager.flush();
            return ApiResponse.success("发送成功", toMessageResponse(message));
        }

        message.setCreatedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MICROS));
        return ApiResponse.success("发送成功", insertOrReadSentMessage(message));
    }

    private static String normalizeClientMessageId(String value) {
        if (value == null) return null;
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        if (!CLIENT_MESSAGE_ID.matcher(normalized).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "消息编号格式无效");
        }
        return normalized;
    }

    private MessageResponse insertOrReadSentMessage(PlatformMessage message) {
        var keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                var statement = connection.prepareStatement("""
                        INSERT INTO platform_message (
                            conversation_id, sender_role, sender_id, client_message_id,
                            content, is_read, created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """, new String[]{"id"});
                statement.setLong(1, message.getConversationId());
                statement.setString(2, message.getSenderRole());
                statement.setLong(3, message.getSenderId());
                statement.setString(4, message.getClientMessageId());
                statement.setString(5, message.getContent());
                statement.setBoolean(6, message.isRead());
                statement.setObject(7, message.getCreatedAt());
                return statement;
            }, keyHolder);
        } catch (DuplicateKeyException duplicate) {
            return readSentMessage(message, duplicate);
        }

        Number id = keyHolder.getKey();
        if (id == null) throw new IllegalStateException("消息已插入但未取得主键");
        message.setId(id.longValue());
        return toMessageResponse(message);
    }

    private MessageResponse readSentMessage(PlatformMessage attempted, DuplicateKeyException duplicate) {
        // READ_COMMITTED lets this query see the winning insert after a duplicate-key collision.
        var existing = jdbc.query("""
                SELECT id, conversation_id, sender_id, sender_role, content, created_at, is_read
                FROM platform_message
                WHERE conversation_id = ? AND sender_role = ? AND sender_id = ? AND client_message_id = ?
                """, (row, index) -> new MessageResponse(
                row.getLong("id"), row.getLong("conversation_id"), row.getLong("sender_id"),
                row.getString("sender_role"), row.getString("content"),
                row.getObject("created_at", LocalDateTime.class), row.getBoolean("is_read")
        ), attempted.getConversationId(), attempted.getSenderRole(), attempted.getSenderId(),
                attempted.getClientMessageId()).stream().findFirst().orElseThrow(() -> duplicate);
        if (!existing.content().equals(attempted.getContent())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "同一消息编号不能用于发送不同内容"
            );
        }
        return existing;
    }

    /**
     * 查询当前身份收到的未读消息数量。
     *
     * 管理员：所有商家发给平台的未读消息。
     * 商家：平台发给当前商家的未读消息。
     */
    @GetMapping("/unread-count")
    @Transactional(readOnly = true)
    public ApiResponse<UnreadCountResponse> unreadCount(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        requireSupportedRole(loginUser);

        if (loginUser.getRole() == UserRole.ADMIN) {
            long count = entityManager.createQuery(
                            """
                            select count(m)
                            from PlatformMessage m
                            where m.senderRole = :senderRole
                              and m.read = false
                            """,
                            Long.class
                    )
                    .setParameter("senderRole", UserRole.MERCHANT.name())
                    .getSingleResult();

            return ApiResponse.success(new UnreadCountResponse(count));
        }

        MerchantEntity merchant = findMerchant(loginUser);

        long count = entityManager.createQuery(
                        """
                        select count(m)
                        from PlatformMessage m
                        join PlatformConversation c
                          on c.id = m.conversationId
                        where c.merchantId = :merchantId
                          and m.senderRole = :senderRole
                          and m.read = false
                        """,
                        Long.class
                )
                .setParameter("merchantId", merchant.getId())
                .setParameter("senderRole", UserRole.ADMIN.name())
                .getSingleResult();

        return ApiResponse.success(new UnreadCountResponse(count));
    }

    /**
     * 将当前会话中指定消息及之前收到的消息标记为已读。
     */
    @PostMapping("/conversations/{conversationId}/read")
    @Transactional
    public ApiResponse<MarkReadResponse> markRead(
            @AuthenticationPrincipal LoginUser loginUser,

            @PathVariable Long conversationId,

            @RequestBody MarkReadRequest request
    ) {
        PlatformConversation conversation = findAccessibleConversation(
                loginUser,
                conversationId
        );

        if (request == null
                || request.lastMessageId() == null
                || request.lastMessageId() <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "消息编号必须大于 0"
            );
        }

        PlatformMessage lastMessage = entityManager.find(
                PlatformMessage.class,
                request.lastMessageId()
        );

        if (lastMessage == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "消息不存在"
            );
        }

        if (!conversation.getId().equals(lastMessage.getConversationId())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "消息不属于当前会话"
            );
        }

        String otherRole = loginUser.getRole() == UserRole.ADMIN
                ? UserRole.MERCHANT.name()
                : UserRole.ADMIN.name();

        int updated = entityManager.createQuery(
                        """
                        update PlatformMessage m
                        set m.read = true
                        where m.conversationId = :conversationId
                          and m.senderRole = :senderRole
                          and m.read = false
                          and m.id <= :lastMessageId
                        """
                )
                .setParameter("conversationId", conversation.getId())
                .setParameter("senderRole", otherRole)
                .setParameter("lastMessageId", request.lastMessageId())
                .executeUpdate();

        return ApiResponse.success(
                "已标记为已读",
                new MarkReadResponse(updated)
        );
    }

    /**
     * 查找当前登录用户可访问的会话。
     *
     * 管理员可以访问所有会话，商家只能访问自己的会话。
     */
    private PlatformConversation findAccessibleConversation(
            LoginUser loginUser,
            Long conversationId
    ) {
        requireSupportedRole(loginUser);

        PlatformConversation conversation = entityManager.find(
                PlatformConversation.class,
                conversationId
        );

        if (conversation == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "会话不存在"
            );
        }

        if (loginUser.getRole() == UserRole.MERCHANT) {
            MerchantEntity merchant = findMerchant(loginUser);

            if (!merchant.getId().equals(conversation.getMerchantId())) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "无权访问该会话"
                );
            }
        }

        return conversation;
    }

    /**
     * 根据登录用户查找对应的商家资料。
     *
     * 如果当前登录用户不是商家，或者没有对应的商家资料，则抛出异常。
     */
    private MerchantEntity findMerchant(LoginUser loginUser) {
        return merchantRepository.findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "当前账号没有对应的商家资料"
                ));
    }

    /**
     * 将会话实体转换为响应对象。
     *
     * 计算当前登录用户的未读消息数量。
     */
    private ConversationResponse toConversationResponse(
            PlatformConversation conversation,
            String merchantName,
            UserRole viewerRole
    ) {
        String otherRole = viewerRole == UserRole.ADMIN
                ? UserRole.MERCHANT.name()
                : UserRole.ADMIN.name();

        long unreadCount = entityManager.createQuery(
                        """
                        select count(m)
                        from PlatformMessage m
                        where m.conversationId = :conversationId
                          and m.senderRole = :senderRole
                          and m.read = false
                        """,
                        Long.class
                )
                .setParameter("conversationId", conversation.getId())
                .setParameter("senderRole", otherRole)
                .getSingleResult();

        return new ConversationResponse(
                conversation.getId(),
                conversation.getMerchantId(),
                merchantName,
                conversation.getCreatedAt(),
                unreadCount
        );
    }

    /**
     * 将消息实体转换为响应对象。
     */
    private MessageResponse toMessageResponse(PlatformMessage message) {
        return new MessageResponse(
                message.getId(),
                message.getConversationId(),
                message.getSenderId(),
                message.getSenderRole(),
                message.getContent(),
                message.getCreatedAt(),
                message.isRead()
        );
    }

    /**
     * 检查登录用户是否具有指定角色。
     * @param loginUser
     * @param requiredRole
     */
    private void requireRole(LoginUser loginUser, UserRole requiredRole) {
        if (loginUser == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        if (loginUser.getRole() != requiredRole) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权访问此功能"
            );
        }
    }

    private void requireSupportedRole(LoginUser loginUser) {
        if (loginUser == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "请先登录"
            );
        }

        if (loginUser.getRole() != UserRole.MERCHANT
                && loginUser.getRole() != UserRole.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权访问此功能"
            );
        }
    }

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

    public record SendMessageRequest(String content, String clientMessageId) {
    }

    public record MarkReadRequest(Long lastMessageId) {
    }

    public record ConversationResponse(
            Long id,
            Long merchantId,
            String merchantName,
            LocalDateTime createdAt,
            long unreadCount
    ) {
    }

    public record MessageResponse(
            Long id,
            Long conversationId,
            Long senderId,
            String senderRole,
            String content,
            LocalDateTime createdAt,
            boolean read
    ) {
    }

    public record UnreadCountResponse(long unreadCount) {
    }

    public record MarkReadResponse(int updatedCount) {
    }

    public record PageResponse<T>(
            List<T> items,
            int page,
            int size,
            long total
    ) {
    }
}
