package com.album.last.support.platform;

import com.album.last.auth.LoginUser;
import com.album.last.common.PageLimits;
import com.album.last.support.ai.FanPlatformAiTaskStore;
import com.album.last.user.UserRole;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class AdminFanSupportService {

    private static final String WAITING = "WAITING_AGENT";
    private static final String IN_PROGRESS = "IN_PROGRESS";
    private static final String CLOSED = "CLOSED";
    private static final String AI_ACTIVE = "AI_ACTIVE";

    // ADMIN / 0 是客服队列共享的已读位置。
    private static final String READ_CURSOR_JOIN = """
            LEFT JOIN fan_platform_read_cursor r
              ON r.conversation_id = c.id AND r.reader_type = 'ADMIN' AND r.reader_id = 0
            """;

    private static final String CONVERSATION_SELECT = """
            SELECT c.id, c.fan_id, c.order_id,
                   CASE WHEN c.status = 'CLOSED' THEN 'AI_ACTIVE' ELSE c.status END AS status,
                   CASE WHEN c.status = 'CLOSED' THEN NULL ELSE c.assigned_admin_id END AS assigned_admin_id,
                   c.updated_at,
                   (SELECT m.body FROM fan_platform_message m WHERE m.conversation_id = c.id
                    ORDER BY m.id DESC LIMIT 1) AS latest_message,
                   (SELECT COUNT(*) FROM fan_platform_message m
                    WHERE m.conversation_id = c.id AND m.sender_type = 'FAN'
                      AND m.id > COALESCE(r.last_read_message_id, 0)) AS unread_count
            FROM fan_platform_conversation c
            """ + READ_CURSOR_JOIN;

    private static final RowMapper<Conversation> CONVERSATION_ROW = (row, index) ->
            new Conversation(row.getLong("id"), row.getLong("fan_id"),
                    row.getObject("order_id", Long.class), row.getString("status"),
                    row.getObject("assigned_admin_id", Long.class),
                    row.getObject("updated_at", LocalDateTime.class),
                    row.getString("latest_message"), row.getLong("unread_count"));

    private static final RowMapper<Message> MESSAGE_ROW = (row, index) ->
            new Message(row.getLong("id"), row.getString("sender_type"), row.getString("body"),
                    row.getObject("created_at", LocalDateTime.class));

    private static final String FIND_REPLY = """
            SELECT id, sender_type, body, created_at FROM fan_platform_message
            WHERE conversation_id = ? AND sender_type = 'ADMIN'
              AND sender_id = ? AND client_message_id = ?
            """;

    private final JdbcTemplate jdbc;
    private final FanPlatformAiTaskStore aiTasks;
    private final FanPlatformHandoffMessages handoffMessages;
    private final FanPlatformReplyNotifier replyNotifier;

    public record Conversation(long id, long fanId, Long orderId, String status,
                               Long assignedAdminId, LocalDateTime updatedAt,
                               String latestMessage, long unreadCount) {}
    public record Message(long id, String senderType, String body, LocalDateTime createdAt) {}
    public record Slice<T>(List<T> items, boolean hasMore) {}
    public record UnreadCount(long unreadCount) {}
    private record Assignment(String status, Long adminId) {}

    /** 统计待接手以及当前管理员负责的会话中的未读用户消息。 */
    @Transactional(readOnly = true)
    public UnreadCount unreadCount(LoginUser user) {
        Long adminId = requireAdmin(user);
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM fan_platform_conversation c
                JOIN fan_platform_message m ON m.conversation_id = c.id AND m.sender_type = 'FAN'
                """ + READ_CURSOR_JOIN + """
                WHERE (c.status = 'WAITING_AGENT'
                       OR (c.status = 'IN_PROGRESS' AND c.assigned_admin_id = ?))
                  AND m.id > COALESCE(r.last_read_message_id, 0)
                """, Long.class, adminId);
        return new UnreadCount(count == null ? 0 : count);
    }

    /** 分页列出最近更新的咨询，并返回消息摘要和未读数。 */
    @Transactional(readOnly = true)
    public Slice<Conversation> list(LoginUser user, int page, int size) {
        requireAdmin(user);
        var pageable = PageLimits.of(page, size);
        return slice(jdbc.query(CONVERSATION_SELECT + """
                ORDER BY c.updated_at DESC, c.id DESC LIMIT ? OFFSET ?
                """, CONVERSATION_ROW, size + 1, pageable.getOffset()), size);
    }

    /** 获取指定会话的状态、负责人、订单关联和消息摘要。 */
    @Transactional(readOnly = true)
    public Conversation get(LoginUser user, long conversationId) {
        requireAdmin(user);
        return jdbc.query(CONVERSATION_SELECT + " WHERE c.id = ?",
                        CONVERSATION_ROW, conversationId)
                .stream().findFirst().orElseThrow(AdminFanSupportService::conversationNotFound);
    }

    /** 读取最新一页消息，或读取指定消息之前的历史。 */
    @Transactional(readOnly = true)
    public Slice<Message> messages(LoginUser user, long conversationId, Long beforeId, int size) {
        requireAdmin(user);
        PageLimits.of(0, size);
        assignment(conversationId, false);
        String query = """
                SELECT id, sender_type, body, created_at FROM fan_platform_message
                WHERE conversation_id = ?
                """;
        String order = " ORDER BY id DESC LIMIT ?";
        List<Message> items = beforeId == null
                ? jdbc.query(query + order, MESSAGE_ROW, conversationId, size + 1)
                : jdbc.query(query + " AND id < ?" + order, MESSAGE_ROW, conversationId, beforeId, size + 1);
        return slice(items, size);
    }

    /** 锁定待人工或由 AI 负责的会话，仅允许一位管理员接手。 */
    @Transactional
    public void claim(LoginUser user, long conversationId) {
        Long adminId = requireAdmin(user);
        Assignment conversation = assignment(conversationId, true);
        if (IN_PROGRESS.equals(conversation.status()) && adminId.equals(conversation.adminId())) {
            return;
        }
        boolean available = (WAITING.equals(conversation.status()) || AI_ACTIVE.equals(conversation.status()))
                && conversation.adminId() == null;
        if (!available && !CLOSED.equals(conversation.status())) {
            throw conflict("该咨询当前无法接手");
        }
        jdbc.update("""
                UPDATE fan_platform_conversation
                SET status = 'IN_PROGRESS', assigned_admin_id = ?, updated_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """, adminId, conversationId);
        aiTasks.cancel(conversationId);
        handoffMessages.append(conversationId, "人工客服已接入");
    }

    /** 验证消息归属后推进共享已读位置，较早的请求不会使进度倒退。 */
    @Transactional
    public void markRead(LoginUser user, long conversationId, long messageId) {
        Long adminId = requireAdmin(user);
        Assignment conversation = assignment(conversationId, true);
        if (!WAITING.equals(conversation.status())) {
            requireActiveOwner(conversation, adminId);
        }
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM fan_platform_message WHERE conversation_id = ? AND id = ?
                """, Integer.class, conversationId, messageId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "消息不存在");
        }
        jdbc.update("""
                INSERT INTO fan_platform_read_cursor
                    (conversation_id, reader_type, reader_id, last_read_message_id)
                VALUES (?, 'ADMIN', 0, ?)
                ON DUPLICATE KEY UPDATE
                    updated_at = CASE WHEN last_read_message_id < ?
                                      THEN CURRENT_TIMESTAMP(6) ELSE updated_at END,
                    last_read_message_id = GREATEST(last_read_message_id, ?)
                """, conversationId, messageId, messageId, messageId);
    }

    /** 由负责人发送回复，并在相同编号和内容重试时返回已保存的消息。 */
    @Transactional
    public Message reply(LoginUser user, long conversationId, String messageKey, String body) {
        Long adminId = requireAdmin(user);
        Assignment conversation = assignment(conversationId, true);
        String text = body.strip();
        if (text.isEmpty() || text.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "消息长度应为 1 到 2000 个字符");
        }
        String key = messageKey.toLowerCase(Locale.ROOT);
        var existing = jdbc.query(FIND_REPLY, MESSAGE_ROW, conversationId, adminId, key).stream().findFirst();
        if (existing.isPresent()) {
            Message original = existing.get();
            if (!original.body().equals(text)) {
                throw conflict("同一消息编号不能发送不同内容");
            }
            return original;
        }
        requireActiveOwner(conversation, adminId);
        jdbc.update("""
                INSERT INTO fan_platform_message
                    (conversation_id, sender_type, sender_id, client_message_id, body)
                VALUES (?, 'ADMIN', ?, ?, ?)
                """, conversationId, adminId, key, text);
        jdbc.update("""
                UPDATE fan_platform_conversation SET updated_at = CURRENT_TIMESTAMP(6) WHERE id = ?
                """, conversationId);
        replyNotifier.publish(conversationId);
        return jdbc.query(FIND_REPLY, MESSAGE_ROW, conversationId, adminId, key)
                .stream().findFirst().orElseThrow(() -> new IllegalStateException("回复写入后未找到"));
    }

    /** 由负责人退出人工并交回 AI，保留原会话和聊天记录。 */
    @Transactional
    public void releaseToAi(LoginUser user, long conversationId) {
        Long adminId = requireAdmin(user);
        Assignment conversation = assignment(conversationId, true);
        if (AI_ACTIVE.equals(conversation.status()) && conversation.adminId() == null) {
            return;
        }
        requireActiveOwner(conversation, adminId);
        jdbc.update("""
                UPDATE fan_platform_conversation
                SET status = 'AI_ACTIVE', assigned_admin_id = NULL, updated_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """, conversationId);
        handoffMessages.append(conversationId, "已切回 AI 客服");
    }

    /** 查询状态和负责人，写操作使用行锁串行处理同一会话。 */
    private Assignment assignment(long conversationId, boolean lock) {
        String sql = """
                SELECT status, assigned_admin_id FROM fan_platform_conversation WHERE id = ?
                """;
        return jdbc.query(lock ? sql + " FOR UPDATE" : sql,
                        (row, index) -> new Assignment(row.getString("status"),
                                row.getObject("assigned_admin_id", Long.class)), conversationId)
                .stream().findFirst().orElseThrow(AdminFanSupportService::conversationNotFound);
    }

    /** 验证登录角色并返回当前管理员 ID。 */
    private static Long requireAdmin(LoginUser user) {
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        if (user.getRole() != UserRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可处理用户咨询");
        }
        return user.getId();
    }

    /** 检查当前管理员是否为会话负责人。 */
    private static void requireOwner(Assignment conversation, Long adminId) {
        if (!adminId.equals(conversation.adminId())) {
            throw conflict("请先接手该咨询，或由已接手的管理员处理");
        }
    }

    /** 检查会话是否处于处理中，并验证操作人是不是负责人。 */
    private static void requireActiveOwner(Assignment conversation, Long adminId) {
        if (!IN_PROGRESS.equals(conversation.status())) {
            throw conflict("该咨询当前无法处理");
        }
        requireOwner(conversation, adminId);
    }

    /** 构造会话状态或负责人冲突的 HTTP 409 错误。 */
    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    /** 构造会话不存在的 HTTP 404 错误。 */
    private static ResponseStatusException conversationNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "会话不存在");
    }

    /** 截出当前页，并用额外查出的一条记录判断是否有下一页。 */
    private static <T> Slice<T> slice(List<T> rows, int size) {
        return new Slice<>(List.copyOf(rows.subList(0, Math.min(rows.size(), size))), rows.size() > size);
    }
}

