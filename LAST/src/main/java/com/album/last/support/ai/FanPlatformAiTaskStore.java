package com.album.last.support.ai;

import com.album.last.support.platform.FanPlatformReplyNotifier;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class FanPlatformAiTaskStore {

    private static final int MAX_ATTEMPTS = 3;
    private static final int RETRY_SECONDS = 10;
    private static final String FALLBACK = "AI 客服暂时无法回复，已为你转接人工客服。";

    private final JdbcTemplate jdbc;
    private final FanPlatformReplyNotifier replyNotifier;

    record Candidate(long messageId, long conversationId) {}
    record Attempt(Candidate task, int number, String question) {}

    /**
     * 将一个新消息加入 AI 任务队列。
     * @param conversationId
     * @param messageId
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(long conversationId, long messageId) {
        jdbc.update("""
                INSERT INTO fan_platform_ai_task (fan_message_id, conversation_id, status)
                VALUES (?, ?, 'PENDING')
                """, messageId, conversationId);
    }

    /**
     * 取消一个会话的所有 AI 任务。
     * @param conversationId
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancel(long conversationId) {
        jdbc.update("""
                UPDATE fan_platform_ai_task SET status = 'CANCELLED'
                WHERE conversation_id = ? AND status IN ('PENDING', 'RUNNING')
                """, conversationId);
    }

    /**
     * 返回一个可执行的 AI 任务。
     * @return
     */
    Optional<Candidate> next() {
        return jdbc.query("""
                SELECT t.fan_message_id, t.conversation_id
                FROM fan_platform_ai_task t
                WHERE t.status IN ('PENDING', 'RUNNING') AND t.due_at <= CURRENT_TIMESTAMP(6)
                  AND NOT EXISTS (
                      SELECT 1 FROM fan_platform_ai_task older
                      WHERE older.conversation_id = t.conversation_id
                        AND older.fan_message_id < t.fan_message_id
                        AND older.status IN ('PENDING', 'RUNNING')
                  )
                ORDER BY t.due_at, t.fan_message_id LIMIT 1
                """, (row, index) -> new Candidate(row.getLong(1), row.getLong(2)))
                .stream().findFirst();
    }

    /**
     * 领取一个 AI 任务，返回当前尝试次数和问题内容。
     * @param task
     * @param leaseSeconds
     * @return
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Attempt> claim(Candidate task, long leaseSeconds) {
        if (!lockAiConversation(task.conversationId())) {
            cancel(task.conversationId());
            return Optional.empty();
        }
        Optional<Integer> current = jdbc.query("""
                SELECT t.attempts FROM fan_platform_ai_task t
                WHERE t.fan_message_id = ? AND t.conversation_id = ?
                  AND t.status IN ('PENDING', 'RUNNING') AND t.due_at <= CURRENT_TIMESTAMP(6)
                  AND NOT EXISTS (
                      SELECT 1 FROM fan_platform_ai_task older
                      WHERE older.conversation_id = t.conversation_id
                        AND older.fan_message_id < t.fan_message_id
                        AND older.status IN ('PENDING', 'RUNNING')
                  )
                FOR UPDATE
                """, (row, index) -> row.getInt(1), task.messageId(), task.conversationId())
                .stream().findFirst();
        if (current.isEmpty()) {
            return Optional.empty();
        }
        if (current.get() >= MAX_ATTEMPTS) {
            moveToHuman(task);
            return Optional.empty();
        }

        String question = jdbc.queryForObject("""
                SELECT body FROM fan_platform_message
                WHERE id = ? AND conversation_id = ? AND sender_type = 'FAN'
                """, String.class, task.messageId(), task.conversationId());
        int attempt = current.get() + 1;
        jdbc.update("""
                UPDATE fan_platform_ai_task
                SET status = 'RUNNING', attempts = ?,
                    due_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6))
                WHERE fan_message_id = ?
                """, attempt, leaseSeconds, task.messageId());
        return Optional.of(new Attempt(task, attempt, question));
    }

    /**
     * 完成一个 AI 任务，将回答写入会话。
     * @param attempt
     * @param answer
     */
    @Transactional
    public void complete(Attempt attempt, String answer) {
        complete(attempt, FanPlatformAnswerService.Answer.reply(answer));
    }

    @Transactional
    public void complete(Attempt attempt, FanPlatformAnswerService.Answer answer) {
        Candidate task = attempt.task();
        if (!lockAiConversation(task.conversationId()) || !ownsAttempt(attempt)) {
            return;
        }
        writeMessage(task, "AI", answer.text());
        if (answer.updateLookupContext()) {
            jdbc.update("""
                    UPDATE fan_platform_conversation
                    SET lookup_order_id = ?, lookup_source_message_id = ?, updated_at = CURRENT_TIMESTAMP(6)
                    WHERE id = ?
                    """, answer.lookupOrderId(), task.messageId(), task.conversationId());
        } else {
            jdbc.update("""
                    UPDATE fan_platform_conversation SET updated_at = CURRENT_TIMESTAMP(6)
                    WHERE id = ?
                    """, task.conversationId());
        }
        jdbc.update("UPDATE fan_platform_ai_task SET status = 'SUCCEEDED' WHERE fan_message_id = ?",
                task.messageId());
        replyNotifier.publish(task.conversationId());
    }

    /**
     * 失败一个 AI 任务，如果尝试次数超过上限则转接人工客服。
     * @param attempt
     */
    @Transactional
    public void fail(Attempt attempt) {
        Candidate task = attempt.task();
        if (!lockAiConversation(task.conversationId()) || !ownsAttempt(attempt)) {
            return;
        }
        if (attempt.number() >= MAX_ATTEMPTS) {
            moveToHuman(task);
            return;
        }
        jdbc.update("""
                UPDATE fan_platform_ai_task
                SET status = 'PENDING', due_at = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP(6))
                WHERE fan_message_id = ?
                """, RETRY_SECONDS, task.messageId());
    }

    /**
     * 锁定一个 AI 会话，确保在处理其 AI 任务时的独占访问。
     * @param conversationId
     * @return
     */
    private boolean lockAiConversation(long conversationId) {
        return jdbc.query("""
                SELECT status FROM fan_platform_conversation WHERE id = ? FOR UPDATE
                """, (row, index) -> row.getString(1), conversationId)
                .stream().findFirst().filter("AI_ACTIVE"::equals).isPresent();
    }

    /**
     * 检查当前事务是否拥有对指定尝试的锁。
     * @param attempt
     * @return
     */
    private boolean ownsAttempt(Attempt attempt) {
        return !jdbc.query("""
                SELECT fan_message_id FROM fan_platform_ai_task
                WHERE fan_message_id = ? AND status = 'RUNNING' AND attempts = ?
                  AND due_at > CURRENT_TIMESTAMP(6)
                FOR UPDATE
                """, (row, index) -> row.getLong(1), attempt.task().messageId(), attempt.number()).isEmpty();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockCurrentAttempt(Attempt attempt) {
        return lockAiConversation(attempt.task().conversationId()) && ownsAttempt(attempt);
    }

    /**
     * 将一个 AI 任务转接给人工客服。
     * @param task
     */
    private void moveToHuman(Candidate task) {
        jdbc.update("UPDATE fan_platform_ai_task SET status = 'FAILED' WHERE fan_message_id = ?",
                task.messageId());
        cancel(task.conversationId());
        writeMessage(task, "HANDOFF", FALLBACK);
        replyNotifier.publish(task.conversationId());
        jdbc.update("""
                UPDATE fan_platform_conversation
                SET status = 'WAITING_AGENT', assigned_admin_id = NULL, updated_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """, task.conversationId());
    }

    /**
     * 将一个消息写入会话。
     * @param task
     * @param senderType
     * @param body
     */
    private void writeMessage(Candidate task, String senderType, String body) {
        String key = "%032x".formatted(task.messageId());
        jdbc.update("""
                INSERT INTO fan_platform_message
                    (conversation_id, sender_type, sender_id, client_message_id, body)
                VALUES (?, ?, 0, ?, ?)
                """, task.conversationId(), senderType, key, body);
    }
}
