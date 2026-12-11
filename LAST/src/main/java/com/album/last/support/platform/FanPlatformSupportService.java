package com.album.last.support.platform;

import com.album.last.auth.LoginUser;
import com.album.last.common.PageLimits;
import com.album.last.order.OrderRepository;
import com.album.last.support.ai.FanPlatformAiTaskStore;
import com.album.last.user.UserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class FanPlatformSupportService {

    private static final RowMapper<Conversation> CONVERSATION_ROW = (row, index) -> {
        String status = row.getString("status");
        return new Conversation(row.getLong("id"), row.getObject("order_id", Long.class),
                "CLOSED".equals(status) ? "AI_ACTIVE" : status,
                row.getObject("updated_at", LocalDateTime.class));
    };

    private static final RowMapper<Message> MESSAGE_ROW = (row, index) ->
            new Message(row.getLong("id"), row.getString("sender_type"), row.getString("body"),
                    row.getObject("created_at", LocalDateTime.class));

    private static final String FIND_SENT_MESSAGE = """
            SELECT id, sender_type, body, created_at
            FROM fan_platform_message
            WHERE conversation_id = ? AND sender_type = 'FAN'
              AND sender_id = ? AND client_message_id = ?
            """;

    private final JdbcTemplate jdbc;
    private final OrderRepository orderRepository;
    private final FanPlatformAiTaskStore aiTasks;
    private final FanPlatformHandoffMessages handoffMessages;
    private final boolean aiRepliesEnabled;

    public FanPlatformSupportService(JdbcTemplate jdbc, OrderRepository orderRepository,
                                     FanPlatformAiTaskStore aiTasks,
                                     FanPlatformHandoffMessages handoffMessages,
                                     @Value("${app.deepseek.platform.replies.enabled:true}") boolean aiRepliesEnabled) {
        this.jdbc = jdbc;
        this.orderRepository = orderRepository;
        this.aiTasks = aiTasks;
        this.handoffMessages = handoffMessages;
        this.aiRepliesEnabled = aiRepliesEnabled;
    }

    public record Conversation(Long id, Long orderId, String status, LocalDateTime updatedAt) {}
    public record ConversationListItem(Long id, Long orderId, String status, LocalDateTime updatedAt,
                                       boolean hasUnreadReply) {}
    public record Message(Long id, String senderType, String body, LocalDateTime createdAt) {}
    public record Slice<T>(List<T> items, boolean hasMore) {}
    public record UnreadCount(long unreadCount) {}

    @Transactional(readOnly = true)
    public UnreadCount unreadCount(LoginUser user) {
        Long fanId = requireFan(user);
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM fan_platform_conversation c
                JOIN fan_platform_message m ON m.conversation_id = c.id
                LEFT JOIN fan_platform_read_cursor r
                  ON r.conversation_id = c.id AND r.reader_type = 'FAN' AND r.reader_id = c.fan_id
                WHERE c.fan_id = ?
                  AND m.sender_type IN ('AI', 'ADMIN')
                  AND m.id > COALESCE(r.last_read_message_id, 0)
                """, Long.class, fanId);
        return new UnreadCount(count == null ? 0L : count);
    }

    @Transactional
    public Conversation open(LoginUser user, Long orderId) {
        Long fanId = requireFan(user);
        if (orderId != null) {
            if (orderId <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "订单编号无效");
            }
            orderRepository.findById(orderId)
                    .filter(order -> fanId.equals(order.getUserId()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在"));
        }

        long scopeKey = orderId == null ? 0L : orderId;
        jdbc.update("""
                INSERT INTO fan_platform_conversation (fan_id, order_id, scope_key, status)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE id = id
                """, fanId, orderId, scopeKey, aiRepliesEnabled ? "AI_ACTIVE" : "WAITING_AGENT");

        // Read the current row even if an earlier order lookup established a MySQL snapshot.
        return jdbc.query("""
                SELECT id, order_id, status, updated_at
                FROM fan_platform_conversation
                WHERE fan_id = ? AND scope_key = ?
                FOR UPDATE
                """, CONVERSATION_ROW, fanId, scopeKey).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("会话保存后未找到"));
    }

    @Transactional(readOnly = true)
    public Slice<ConversationListItem> list(LoginUser user, int page, int size) {
        Long fanId = requireFan(user);
        var pageable = PageLimits.of(page, size);
        return slice(jdbc.query("""
                SELECT c.id, c.order_id, c.status, c.updated_at, EXISTS (
                    SELECT 1 FROM fan_platform_message m
                    WHERE m.conversation_id = c.id
                      AND m.sender_type IN ('AI', 'ADMIN')
                      AND m.id > COALESCE(r.last_read_message_id, 0)
                ) AS has_unread_reply
                FROM fan_platform_conversation c
                LEFT JOIN fan_platform_read_cursor r
                  ON r.conversation_id = c.id AND r.reader_type = 'FAN' AND r.reader_id = c.fan_id
                WHERE c.fan_id = ?
                ORDER BY c.updated_at DESC, c.id DESC
                LIMIT ? OFFSET ?
                """, (row, index) -> {
            var conversation = CONVERSATION_ROW.mapRow(row, index);
            return new ConversationListItem(conversation.id(), conversation.orderId(), conversation.status(),
                    conversation.updatedAt(), row.getBoolean("has_unread_reply"));
        }, fanId, size + 1, pageable.getOffset()), size);
    }

    @Transactional(readOnly = true)
    public Conversation get(LoginUser user, Long conversationId) {
        return requireOwnConversation(requireFan(user), conversationId, false);
    }

    @Transactional(readOnly = true)
    public Slice<Message> messages(LoginUser user, Long conversationId, Long beforeId, int size) {
        requireOwnConversation(requireFan(user), conversationId, false);
        PageLimits.of(0, size);
        String sql = """
                SELECT id, sender_type, body, created_at
                FROM fan_platform_message
                WHERE conversation_id = ?
                """;
        String page = " ORDER BY id DESC LIMIT ?";
        List<Message> rows = beforeId == null
                ? jdbc.query(sql + page, MESSAGE_ROW, conversationId, size + 1)
                : jdbc.query(sql + " AND id < ?" + page, MESSAGE_ROW, conversationId, beforeId, size + 1);
        return slice(rows, size);
    }

    @Transactional
    public Message send(LoginUser user, Long conversationId, String clientMessageId, String body) {
        Long fanId = requireFan(user);
        Conversation conversation = requireOwnConversation(fanId, conversationId, true);
        String text = body == null ? "" : body.strip();
        if (text.isEmpty() || text.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "消息须为 1 至 2000 个字符");
        }
        String key = clientMessageId.toLowerCase(Locale.ROOT);
        var existing = jdbc.query(FIND_SENT_MESSAGE, MESSAGE_ROW, conversationId, fanId, key)
                .stream().findFirst();
        if (existing.isPresent()) {
            Message original = existing.get();
            if (!original.body().equals(text)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "同一消息编号不能用于发送不同内容");
            }
            return original;
        }
        jdbc.update("""
                INSERT INTO fan_platform_message
                    (conversation_id, sender_type, sender_id, client_message_id, body)
                VALUES (?, 'FAN', ?, ?, ?)
                """, conversationId, fanId, key, text);
        // Preserve existing conversations that were closed before the AI handoff was introduced.
        jdbc.update("""
                UPDATE fan_platform_conversation
                SET updated_at = CURRENT_TIMESTAMP(6),
                    assigned_admin_id = CASE WHEN status = 'CLOSED' THEN NULL ELSE assigned_admin_id END,
                    status = CASE WHEN status = 'CLOSED' THEN 'AI_ACTIVE' ELSE status END
                WHERE id = ?
                """, conversationId);

        Message saved = jdbc.query(FIND_SENT_MESSAGE, MESSAGE_ROW, conversationId, fanId, key)
                .stream().findFirst().orElseThrow(() -> new IllegalStateException("消息保存后未找到"));
        if (aiRepliesEnabled && "AI_ACTIVE".equals(conversation.status())) {
            aiTasks.enqueue(conversationId, saved.id());
        }
        return saved;
    }

    @Transactional
    public Conversation handoff(LoginUser user, Long conversationId) {
        Long fanId = requireFan(user);
        Conversation conversation = requireOwnConversation(fanId, conversationId, true);
        if (!"AI_ACTIVE".equals(conversation.status())) {
            return conversation;
        }
        aiTasks.cancel(conversationId);
        jdbc.update("""
                UPDATE fan_platform_conversation
                SET status = 'WAITING_AGENT', assigned_admin_id = NULL, updated_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """, conversationId);
        handoffMessages.append(conversationId, "已转人工，等待客服接入");
        return requireOwnConversation(fanId, conversationId, true);
    }

    @Transactional
    public void markRead(LoginUser user, Long conversationId, Long messageId) {
        Long fanId = requireFan(user);
        requireOwnConversation(fanId, conversationId, false);
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM fan_platform_message WHERE conversation_id = ? AND id = ?
                """, Integer.class, conversationId, messageId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "消息不存在");
        }
        jdbc.update("""
                INSERT INTO fan_platform_read_cursor
                    (conversation_id, reader_type, reader_id, last_read_message_id)
                VALUES (?, 'FAN', ?, ?)
                ON DUPLICATE KEY UPDATE
                    updated_at = CASE WHEN last_read_message_id < ? THEN CURRENT_TIMESTAMP(6)
                                      ELSE updated_at END,
                    last_read_message_id = GREATEST(last_read_message_id, ?)
                """, conversationId, fanId, messageId, messageId, messageId);
    }

    private Conversation requireOwnConversation(Long fanId, Long conversationId, boolean lock) {
        String sql = """
                SELECT id, order_id, status, updated_at
                FROM fan_platform_conversation WHERE id = ? AND fan_id = ?
                """;
        return jdbc.query(lock ? sql + " FOR UPDATE" : sql, CONVERSATION_ROW, conversationId, fanId)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "会话不存在"));
    }

    private static Long requireFan(LoginUser user) {
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        if (user.getRole() != UserRole.FAN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有粉丝可以发起咨询");
        }
        return user.getId();
    }

    private static <T> Slice<T> slice(List<T> rows, int size) {
        return new Slice<>(List.copyOf(rows.subList(0, Math.min(rows.size(), size))), rows.size() > size);
    }
}
