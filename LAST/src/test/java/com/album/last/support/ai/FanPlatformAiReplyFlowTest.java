package com.album.last.support.ai;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.auth.LoginUser;
import com.album.last.notification.realtime.NotificationCreated;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.support.platform.AdminFanSupportService;
import com.album.last.support.platform.FanPlatformSupportService;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import com.album.last.activity.service.FanActivityListService;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.mockito.Mockito.never;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;

import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@RecordApplicationEvents
class FanPlatformAiReplyFlowTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ApplicationEvents applicationEvents;
    @Autowired private FanPlatformSupportService fanSupport;
    @Autowired private AdminFanSupportService adminSupport;
    @Autowired private FanPlatformAiTaskStore tasks;
    @Autowired private FanPlatformAiReplyScheduler scheduler;
    @Autowired private FanPlatformSupportLookup lookup;
    @Autowired private FanPlatformWaitlistLookup waitlistLookup;
    @Autowired private WaitlistEntryRepository waitlistEntries;
    @Autowired private ActivityRepository activities;
    @Autowired private OrderRepository orders;
    @Autowired private RefundRequestRepository refunds;

    @Autowired private RefundReminderService reminders;
    @Autowired private com.album.last.merchant.MerchantRepository merchantRepo;
    @Autowired private FanPlatformKnowledgeBase knowledge;
    private final ObjectMapper json = new ObjectMapper();
    private final FanActivityListService activityList = mock(FanActivityListService.class);
    private DeepSeekClient client;
    private FanPlatformAiReplyService replies;
    private LoginUser fan;
    private long conversation;
    private Long orderId;
    private Long refundId;
    private Long waitlistActivityId;
    private final List<Long> waitlistEntryIds = new ArrayList<>();

    @BeforeEach
    void prepare() throws Exception {
        String migration = Files.readString(Path.of("sql", "last-required-schema.sql"));
        var tables = Pattern.compile(
                "(?s)(CREATE TABLE IF NOT EXISTS fan_platform_.*?\\)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;")
                .matcher(migration);
        while (tables.find()) {
            jdbc.execute(tables.group(1));
        }
        jdbc.execute("""
                ALTER TABLE fan_platform_conversation
                ADD COLUMN IF NOT EXISTS assigned_admin_id BIGINT NULL AFTER status
                """);

        fan = new LoginUser(9601L, "support-fan", UserRole.FAN);
        var opened = fanSupport.open(fan, null);
        conversation = opened.id();
        assertEquals("AI_ACTIVE", opened.status());
        client = mock(DeepSeekClient.class);
        var answers = new FanPlatformAnswerService(knowledge, client, lookup, waitlistLookup, activityList, jdbc, reminders);
        replies = new FanPlatformAiReplyService(tasks, answers, 30);
    }

    @AfterEach
    void cleanUp() {
        if (conversation != 0) {
            jdbc.update("DELETE FROM fan_platform_ai_task WHERE conversation_id = ?", conversation);
            jdbc.update("DELETE FROM fan_platform_message WHERE conversation_id = ?", conversation);
            jdbc.update("DELETE FROM fan_platform_conversation WHERE id = ?", conversation);
        }
        if (refundId != null) refunds.deleteById(refundId);
        if (orderId != null) orders.deleteById(orderId);
        waitlistEntries.deleteAllById(waitlistEntryIds);
        if (waitlistActivityId != null) activities.deleteById(waitlistActivityId);
    }

    @Test
    void retriesOfTheSameUserMessageProduceOneAiReply() {
        assertNotNull(scheduler);
        String key = messageKey();
        var sent = fanSupport.send(fan, conversation, key, "怎么申请退款？");
        assertEquals(sent.id(), fanSupport.send(fan, conversation, key, sent.body()).id());
        assertEquals("PENDING", taskStatus(sent.id()));

        when(client.chat(anyString(), anyString())).thenReturn("DOC/REFUND_GUIDE");
        replies.processNext();
        replies.processNext();

        verify(client, times(1)).chat(anyString(), contains(sent.body()));
        verify(client, never()).generate(anyString(), anyString());
        assertEquals("SUCCEEDED", taskStatus(sent.id()));
        var history = fanSupport.messages(fan, conversation, null, 10).items();
        assertEquals(2, history.size());
        assertEquals("AI", history.get(0).senderType());
        assertEquals(1, applicationEvents.stream(NotificationCreated.class)
                .filter(event -> Long.valueOf(conversation).equals(event.platformConversationId())
                        && fan.getId().equals(event.userId()))
                .count());
        assertEquals(1, fanSupport.unreadCount(fan).unreadCount());
        fanSupport.markRead(fan, conversation, history.get(0).id());
        assertEquals(0, fanSupport.unreadCount(fan).unreadCount());
        assertEquals("请在「我的订单」找到对应订单。如果页面显示「申请退款」，"
                + "可以点击按钮、填写原因并提交，之后在订单页面查看处理进度。", history.get(0).body());
    }

    @Test
    void offTopicAndFreeFormRepliesNeverReachTheConversation() {
        String question = "用 Java 写一个冒泡排序";
        when(client.chat(anyString(), anyString())).thenReturn("REFUSE", "DOC/../../application.yml");
        assertTrue(ask(question).contains("LAST 平台"));
        var sent = fanSupport.send(fan, conversation, messageKey(), question);
        replies.processNext();
        assertEquals("SUCCEEDED", taskStatus(sent.id()));
        assertTrue(fanSupport.messages(fan, conversation, null, 10).items().get(0).body().contains("暂时无法"));
        verify(client, never()).generate(anyString(), anyString());
    }

    @Test
    void statusToolsUseTheBoundOrderAndCheckItsOwner() {
        String question = "退款何时到账？";
        when(client.chat(anyString(), anyString())).thenReturn("REFUND");
        when(client.generate(anyString(), anyString())).thenAnswer(call ->
                json.readTree((String) call.getArgument(1))
                        .required("本次后端资料").required("查询结果").asText());
        String openOrder = "你想查哪笔订单？可以发送订单编号（例如 #388），或复制「已购专辑」里的完整订单号。";
        String missing = "当前账号下未找到这笔订单，请核对订单号。";
        assertEquals(openOrder, ask(question));

        var order = new OrderEntity();
        order.setOrderNo("ALB" + UUID.randomUUID().toString().replace("-", ""));
        order.setActivityId(1L);
        order.setAlbumId(1L);
        order.setMerchantId(1L);
        order.setUserId(fan.getId());
        order.setStatus(OrderStatus.PAID);
        order.setUnitPrice(BigDecimal.ONE);
        order.setTotalAmount(BigDecimal.ONE);
        order.setPaymentDeadline(LocalDateTime.now().plusMinutes(10));
        orderId = orders.saveAndFlush(order).getId();

        var refund = new RefundRequestEntity();
        refund.setOrderId(orderId);
        refund.setFanId(fan.getId());
        refund.setMerchantId(order.getMerchantId());
        refund.setReason("测试退款");
        refund.setAppliedAt(LocalDateTime.now());
        refund.setRemindAfter(refund.getAppliedAt().plusHours(24));
        refund.setExpireAt(refund.getAppliedAt().plusHours(72));
        refundId = refunds.saveAndFlush(refund).getId();

        jdbc.update("UPDATE fan_platform_conversation SET order_id = ? WHERE id = ?", orderId, conversation);
        assertEquals("当前退款申请正在等待商家审核。需要进一步核实，可以点击「转人工」。", ask(question));

        when(client.chat(anyString(), anyString())).thenReturn("ORDER", "REFUND");
        assertEquals("该订单的状态是「已付款」。", ask("订单状态？"));

        jdbc.update("UPDATE refund_request SET status = 'PLATFORM_REJECTED', decision_reason = ? WHERE id = ?",
                "已核实订单，不同意退款", refundId);
        String rejection = "当前退款申请已被平台拒绝。审核记录中的拒绝理由：已核实订单，不同意退款";
        when(client.chat(anyString(), anyString())).thenReturn("REFUND", "ORDER", "REFUND");
        assertEquals(rejection, ask("这笔退款为什么没通过？"));
        assertTrue(ask("订单号#" + orderId).contains(rejection));
        assertEquals(missing, ask("查一下订单 #9223372036854775807 的退款"));
        assertEquals(openOrder, ask("那为什么被拒绝？"));
        jdbc.update("UPDATE fan_platform_conversation SET order_id = NULL WHERE id = ?", conversation);
        assertEquals(rejection, ask("帮我查一下订单 #" + orderId + " 的退款为什么被拒绝"));
        assertEquals(rejection, ask("我的退款过了72小时吗"));
        assertEquals(rejection, ask(orderId.toString()));
        assertEquals(rejection, ask("查询退款 " + order.getOrderNo()));

        // Bind the conversation to a different ID. Follow-ups must still use the verified order.
        jdbc.update("UPDATE fan_platform_conversation SET order_id = ? WHERE id = ?", Long.MAX_VALUE, conversation);
        assertEquals(rejection, ask("那为什么被拒绝？"));
        var admin = new LoginUser(9602L, "support-admin", UserRole.ADMIN);
        fanSupport.handoff(fan, conversation);
        adminSupport.claim(admin, conversation);
        adminSupport.releaseToAi(admin, conversation);
        assertEquals(missing, ask(question));
        jdbc.update("UPDATE fan_platform_conversation SET order_id = NULL WHERE id = ?", conversation);
        assertEquals(openOrder, ask(question));
        assertEquals(rejection, ask("查询退款 " + order.getOrderNo()));

        assertTrue(ask("#" + orderId + " 和 #9223372036854775807 的退款").contains("多个订单"));
        assertTrue(ask("查 #999999999999999999999 的退款").contains("格式有误"));

        order.setUserId(fan.getId() + 1);
        orders.saveAndFlush(order);
        assertEquals(missing, ask("订单号" + orderId + "的退款呢"));
        assertEquals(missing, ask(order.getOrderNo()));
        jdbc.update("UPDATE fan_platform_conversation SET order_id = ? WHERE id = ?", orderId, conversation);
        assertEquals(openOrder, ask(question));
    }

    @Test
    void waitlistQueryInGeneralConversationOnlyShowsTheOwnersRecords() {
        when(client.chat(anyString(), anyString())).thenReturn("WAITLIST");
        when(client.generate(anyString(), anyString())).thenAnswer(call ->
                json.readTree((String) call.getArgument(1)).required("本次后端资料").toString());
        LocalDateTime now = LocalDateTime.now();
        saveWaitlistEntry(9603L, 78001L, WaitlistStatus.FULFILLED, now.plusMinutes(1));
        assertTrue(ask("帮我查一下我的候补").contains("\"本人候补记录总数\":0"));

        var activity = new ActivityEntity();
        activity.setMerchantId(1L);
        activity.setAlbumId(1L);
        activity.setName("候补测试活动");
        activity.setPrice(BigDecimal.ONE);
        activity.setTotalStock(1);
        activity.setAvailableStock(0);
        activity.setPurchaseLimit(1);
        activity.setPaymentTimeoutMinutes(10);
        waitlistActivityId = activities.saveAndFlush(activity).getId();
        saveWaitlistEntry(fan.getId(), waitlistActivityId, WaitlistStatus.OFFERED, now);
        for (int i = 1; i <= 5; i++) {
            saveWaitlistEntry(fan.getId(), 78100L + i, WaitlistStatus.WAITING, now.minusMinutes(i));
        }

        // A misclassified request must still use the fan stored on the conversation.
        String answer = ask("查一下用户 9603 的候补进度");
        assertTrue(answer.contains("候补测试活动"));
        assertTrue(answer.contains("OFFERED"));
        assertTrue(answer.contains("\"本人候补记录总数\":6"));
        assertFalse(answer.contains("78001"));
        assertFalse(answer.contains("78105"));
    }

    @Test
    void followUpUsesPriorConversationAndLatestWaitlistFacts() {
        saveWaitlistEntry(fan.getId(), 78200L, WaitlistStatus.WAITING, LocalDateTime.now());
        when(client.chat(anyString(), anyString())).thenReturn("WAITLIST");
        when(client.generate(anyString(), anyString())).thenReturn("你目前还在候补。", "平台没有提供预计时间。");
        assertEquals("你目前还在候补。", ask("我是否候补成功"));
        assertEquals("平台没有提供预计时间。", ask("那还要多久？"));
        verify(client).chat(anyString(), contains("你目前还在候补。"));
        verify(client).generate(contains("不猜候补排名"), org.mockito.ArgumentMatchers.argThat(
                input -> input.contains("那还要多久") && input.contains("78200") && input.contains("查询未提供")));
    }

    @Test
    void publicActivityQuestionAndGeneralQuestionGenerateReplies() {
        when(client.chat(anyString(), anyString())).thenReturn("ACTIVITIES", "GENERAL");
        when(activityList.getActivities(null, 0, 10)).thenReturn(
                new FanActivityListService.ActivityPageResponse(List.of(), 0, 10, 0, 0));
        when(client.generate(anyString(), anyString())).thenReturn("暂时没有已发布且未结束的活动。", "请问遇到了什么问题？");
        assertEquals("暂时没有已发布且未结束的活动。", ask("最近有新活动吗？"));
        verify(client).generate(anyString(), contains("\"范围内总数\":0"));
        assertEquals("请问遇到了什么问题？", ask("我用这个平台遇到了问题"));
        verify(client).generate(anyString(), contains("本轮未查询额外业务数据"));
    }
    @Test
    void reminderRequiresBoundOrder() {
        when(client.chat(anyString(), anyString())).thenReturn("REFUND_REMIND");
        assertTrue(ask("帮我催一下").contains("从对应订单进入咨询"));
        verify(client, never()).generate(anyString(), anyString());
    }

    @Test
    void quotedQuestionAndNegativeRequestStillGoThroughClassification() {
        when(client.chat(anyString(), anyString())).thenReturn("GENERAL");
        when(client.generate(anyString(), anyString())).thenReturn("了解。");
        assertEquals("了解。", ask("“能不能帮我催一催我订单的退款”是什么意思？"));
        assertEquals("了解。", ask("先不要帮我催一下退款"));
        assertEquals("了解。", ask("现在可以催退款吗？"));
    }

    @ParameterizedTest
    @ValueSource(ints = {25, 72, 96})
    void pendingRefundNotifiesMerchantOnlyOnceAfterFirstDay(int ageInHours) {
        var merchant = new com.album.last.merchant.MerchantEntity();
        merchant.setUserId(89601L);
        merchant.setMerchantName("催办测试商家");
        merchant.setContactName("测试");
        merchant.setContactPhone("1234567890");
        merchant.setDescription("退款催办测试");
        merchant = merchantRepo.saveAndFlush(merchant);
        try {
            var order = new OrderEntity();
            order.setOrderNo(UUID.randomUUID().toString());
            order.setActivityId(1L);
            order.setAlbumId(1L);
            order.setMerchantId(merchant.getId());
            order.setUserId(fan.getId());
            order.setStatus(OrderStatus.PAID);
            order.setUnitPrice(BigDecimal.ONE);
            order.setTotalAmount(BigDecimal.ONE);
            order.setPaymentDeadline(LocalDateTime.now().plusMinutes(10));
            orderId = orders.saveAndFlush(order).getId();
            var request = new RefundRequestEntity();
            request.setOrderId(orderId);
            request.setFanId(fan.getId());
            request.setMerchantId(merchant.getId());
            request.setReason("测试退款");
            request.setAppliedAt(LocalDateTime.now());
            request.setRemindAfter(request.getAppliedAt().plusHours(24));
            request.setExpireAt(request.getAppliedAt().plusHours(72));
            refundId = refunds.saveAndFlush(request).getId();
            jdbc.update("UPDATE fan_platform_conversation SET order_id = ? WHERE id = ?", orderId, conversation);
            when(client.chat(anyString(), anyString())).thenReturn("REFUND_REMIND");
            String directRequest = "能不能帮我催一催我订单的退款";
            assertTrue(ask(directRequest).contains("最早可在"));
            var applied = LocalDateTime.now().minusHours(ageInHours);
            jdbc.update("UPDATE refund_request SET applied_at = ?, remind_after = ?, expire_at = ? WHERE id = ?",
                    applied, applied.plusHours(24), applied.plusHours(72), refundId);
            jdbc.update("UPDATE fan_platform_conversation SET lookup_order_id = ?, lookup_source_message_id = ? WHERE id = ?",
                    orderId + 1000, fanSupport.messages(fan, conversation, null, 10).items().get(0).id(), conversation);
            assertTrue(ask(directRequest).contains("尚未发送催办"));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM notification WHERE user_id = ? AND type = 'REFUND_REMINDER'",
                    Integer.class, merchant.getUserId()));
            org.junit.jupiter.api.Assertions.assertNull(refunds.findById(refundId).orElseThrow().getRemindedAt());
            jdbc.update("UPDATE fan_platform_conversation SET lookup_order_id = ? WHERE id = ?", orderId, conversation);
            var pending = fanSupport.send(fan, conversation, messageKey(), directRequest);
            var firstAttempt = tasks.claim(
                    new FanPlatformAiTaskStore.Candidate(pending.id(), conversation), 60).orElseThrow();
            assertTrue(reminders.remind(firstAttempt).contains("已提醒商家"));
            // Simulate a lost reply after the reminder transaction committed.
            makeDue(pending.id());
            replies.processNext();
            tasks.complete(firstAttempt, "过期任务的回复");
            assertEquals("SUCCEEDED", taskStatus(pending.id()));
            String firstReply = fanSupport.messages(fan, conversation, null, 10).items().get(0).body();
            assertTrue(firstReply.contains("此前已于"));
            assertEquals(ageInHours >= 72, firstReply.contains("申请平台介入"));
            assertEquals("PENDING_MERCHANT", refunds.findById(refundId).orElseThrow().getStatus().name());
            verify(client, never()).chat(anyString(), anyString());
            assertTrue(ask("再催一次").contains("此前已于"));
            assertNotNull(refunds.findById(refundId).orElseThrow().getRemindedAt());
            jdbc.update("UPDATE refund_request SET expire_at = ? WHERE id = ?", LocalDateTime.now().minusMinutes(1), refundId);
            String repeat = ask("现在催一下");
            assertTrue(repeat.contains("此前已于"));
            assertTrue(repeat.contains("申请平台介入"));
            jdbc.update("UPDATE refund_request SET status = 'PLATFORM_REVIEW' WHERE id = ?", refundId);
            assertTrue(ask(directRequest).contains("正在由平台审核"));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM notification WHERE user_id = ? AND type = 'REFUND_REMINDER'",
                    Integer.class, merchant.getUserId()));
        } finally {
            jdbc.update("DELETE FROM notification WHERE user_id = ? AND type = 'REFUND_REMINDER'", merchant.getUserId());
            merchantRepo.deleteById(merchant.getId());
        }
    }

    private void saveWaitlistEntry(long userId, long activityId, WaitlistStatus status, LocalDateTime joinedAt) {
        var entry = new WaitlistEntryEntity();
        entry.setUserId(userId);
        entry.setActivityId(activityId);
        entry.setStatus(status);
        entry.setJoinedAt(joinedAt);
        waitlistEntryIds.add(waitlistEntries.saveAndFlush(entry).getId());
    }

    private String ask(String question) {
        fanSupport.send(fan, conversation, messageKey(), question);
        replies.processNext();
        return fanSupport.messages(fan, conversation, null, 10).items().get(0).body();
    }

    @Test
    void cannotAppendAnOldAiReplyAfterTakeoverAndRelease() {
        var sent = fanSupport.send(fan, conversation, messageKey(), "Please help.");
        var admin = new LoginUser(9602L, "support-admin", UserRole.ADMIN);
        when(client.chat(anyString(), anyString())).thenAnswer(invocation -> {
            adminSupport.claim(admin, conversation);
            adminSupport.releaseToAi(admin, conversation);
            return "REFUND_REMIND";
        });

        replies.processNext();

        assertEquals("CANCELLED", taskStatus(sent.id()));
        assertEquals("AI_ACTIVE", fanSupport.get(fan, conversation).status());
        var history = fanSupport.messages(fan, conversation, null, 10).items();
        assertEquals(3, history.size());
        assertEquals("已切回 AI 客服", history.get(0).body());
        assertEquals("人工客服已接入", history.get(1).body());
    }

    @Test
    void expiredLeaseCanBeReclaimedAndItsOldResultIsIgnored() {
        var sent = fanSupport.send(fan, conversation, messageKey(), "What should I do?");
        var first = tasks.claim(tasks.next().orElseThrow(), 60).orElseThrow();
        makeDue(sent.id());
        var second = tasks.claim(tasks.next().orElseThrow(), 60).orElseThrow();

        tasks.complete(first, FanPlatformAnswerService.Answer.lookup("Old worker result", 388L));
        assertFalse(lookup.lookup(conversation, null, true).found());
        assertEquals(null, jdbc.queryForObject("""
                SELECT lookup_source_message_id FROM fan_platform_conversation WHERE id = ?
                """, Long.class, conversation));
        assertEquals("RUNNING", taskStatus(sent.id()));
        tasks.complete(second, "Recovered result");

        verify(client, never()).generate(anyString(), anyString());
        assertEquals("SUCCEEDED", taskStatus(sent.id()));
        assertEquals("Recovered result", fanSupport.messages(fan, conversation, null, 10).items().get(0).body());
    }

    @Test
    void repeatedFailureMovesTheConversationToTheHumanQueue() {
        var sent = fanSupport.send(fan, conversation, messageKey(), "Can someone help?");
        var failingAnswers = mock(FanPlatformAnswerService.class);
        when(failingAnswers.answer(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("Database unavailable"));
        var failingReplies = new FanPlatformAiReplyService(tasks, failingAnswers, 30);
        for (int attempt = 1; attempt <= 3; attempt++) {
            makeDue(sent.id());
            failingReplies.processNext();
        }

        assertEquals("FAILED", taskStatus(sent.id()));
        assertEquals("WAITING_AGENT", fanSupport.get(fan, conversation).status());
        assertEquals("HANDOFF", fanSupport.messages(fan, conversation, null, 10).items().get(0).senderType());
        var followUp = fanSupport.send(fan, conversation, messageKey(), "Another question");
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM fan_platform_ai_task WHERE fan_message_id = ?
                """, Integer.class, followUp.id()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"REFUND", "ORDER"})
    void queryResultAndLookupContextSurviveGenerationTimeout(String route) {
        var order = new OrderEntity();
        order.setOrderNo("ALB" + UUID.randomUUID().toString().replace("-", ""));
        order.setActivityId(1L);
        order.setAlbumId(1L);
        order.setMerchantId(1L);
        order.setUserId(fan.getId());
        order.setStatus(OrderStatus.PAID);
        order.setUnitPrice(BigDecimal.ONE);
        order.setTotalAmount(BigDecimal.ONE);
        order.setPaymentDeadline(LocalDateTime.now().plusMinutes(10));
        orderId = orders.saveAndFlush(order).getId();
        jdbc.update("UPDATE fan_platform_conversation SET order_id = ? WHERE id = ?", orderId, conversation);
        when(client.chat(anyString(), anyString())).thenReturn(route);
        when(client.generate(anyString(), anyString())).thenThrow(new IllegalStateException("Mock timeout"));

        String expected = lookup.lookup(conversation, null, "REFUND".equals(route)).text();
        assertEquals(expected, ask("帮我查一下"));
        assertEquals(orderId, jdbc.queryForObject(
                "SELECT lookup_order_id FROM fan_platform_conversation WHERE id = ?", Long.class, conversation));
        assertEquals("AI_ACTIVE", fanSupport.get(fan, conversation).status());
    }

    @Test
    void modelClassificationFailureReturnsOneUsefulMessageWithoutRetrying() {
        var sent = fanSupport.send(fan, conversation, messageKey(), "请帮忙");
        when(client.chat(anyString(), anyString())).thenThrow(new IllegalStateException("Mock timeout"));

        replies.processNext();
        replies.processNext();

        assertEquals("SUCCEEDED", taskStatus(sent.id()));
        assertEquals(2, fanSupport.messages(fan, conversation, null, 10).items().size());
        assertTrue(fanSupport.messages(fan, conversation, null, 10).items().get(0).body().contains("转人工"));
        verify(client, times(1)).chat(anyString(), anyString());
    }

    @Test
    void waitlistAndActivityQueriesUseTemplatesWhenGenerationFails() {
        saveWaitlistEntry(fan.getId(), 78200L, WaitlistStatus.WAITING, LocalDateTime.now());
        when(client.chat(anyString(), anyString())).thenReturn("WAITLIST", "ACTIVITIES");
        when(client.generate(anyString(), anyString())).thenThrow(new IllegalStateException("Mock timeout"));
        when(activityList.getActivities(null, 0, 10)).thenReturn(
                new FanActivityListService.ActivityPageResponse(List.of(), 0, 10, 0, 0));
        String answer = ask("候补怎样了");
        assertTrue(answer.contains("共查询到 1 条"));
        assertTrue(answer.contains("正在排队"));
        assertEquals("当前查询范围内没有可展示的活动。", ask("最近的活动"));
    }

    @Test
    void takeoverDuringGenerationDiscardsEvenTheFallbackReply() {
        var sent = fanSupport.send(fan, conversation, messageKey(), "请帮忙");
        when(client.chat(anyString(), anyString())).thenReturn("GENERAL");
        when(client.generate(anyString(), anyString())).thenAnswer(call -> {
            fanSupport.handoff(fan, conversation);
            throw new IllegalStateException("Mock timeout after takeover");
        });

        replies.processNext();

        assertEquals("CANCELLED", taskStatus(sent.id()));
        assertEquals("WAITING_AGENT", fanSupport.get(fan, conversation).status());
        assertTrue(fanSupport.messages(fan, conversation, null, 10).items().stream()
                .noneMatch(message -> "AI".equals(message.senderType())));
    }

    @Test
    void claimRechecksOrderAndRejectsDuplicateWorkers() throws Exception {
        var firstMessage = fanSupport.send(fan, conversation, messageKey(), "第一个问题");
        var secondMessage = fanSupport.send(fan, conversation, messageKey(), "第二个问题");
        var first = new FanPlatformAiTaskStore.Candidate(firstMessage.id(), conversation);
        var second = new FanPlatformAiTaskStore.Candidate(secondMessage.id(), conversation);
        assertTrue(tasks.claim(second, 60).isEmpty());

        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var one = pool.submit(() -> { start.await(); return tasks.claim(first, 60); });
            var two = pool.submit(() -> { start.await(); return tasks.claim(first, 60); });
            start.countDown();
            var a = one.get(5, java.util.concurrent.TimeUnit.SECONDS);
            var b = two.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(a.isPresent() ^ b.isPresent());
            assertTrue(tasks.claim(second, 60).isEmpty());
            tasks.complete(a.orElseGet(b::orElseThrow), "第一条回答");
            var next = tasks.claim(second, 60).orElseThrow();
            tasks.complete(next, "第二条回答");
            var messages = fanSupport.messages(fan, conversation, null, 10).items();
            assertEquals("第二条回答", messages.get(0).body());
            assertEquals("第一条回答", messages.get(1).body());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void schedulerAnswersAnotherConversationWhileOneModelCallIsBlocked() throws Exception {
        var executor = new FanPlatformAiExecutorConfiguration().fanPlatformAiExecutor(2);
        executor.initialize();
        var asyncScheduler = new FanPlatformAiReplyScheduler(replies, executor);
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var otherFan = new LoginUser(99002L, "concurrent-fan", UserRole.FAN);
        long otherConversation = 0;
        when(client.chat(anyString(), anyString())).thenAnswer(call -> {
            if (((String) call.getArgument(1)).contains("慢问题")) {
                started.countDown();
                if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Test release timed out");
                }
            }
            return "DOC/REFUND_GUIDE";
        });
        try {
            var slow = fanSupport.send(fan, conversation, messageKey(), "慢问题");
            asyncScheduler.poll();
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            otherConversation = fanSupport.open(otherFan, null).id();
            var fast = fanSupport.send(otherFan, otherConversation, messageKey(), "快问题");
            var second = fanSupport.send(fan, conversation, messageKey(), "同会话第二个问题");

            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (!"SUCCEEDED".equals(taskStatus(fast.id())) && System.nanoTime() < deadline) {
                asyncScheduler.poll();
                Thread.sleep(20);
            }

            assertEquals("SUCCEEDED", taskStatus(fast.id()));
            assertEquals("RUNNING", taskStatus(slow.id()));
            assertEquals("PENDING", taskStatus(second.id()));
            assertEquals(2, fanSupport.messages(otherFan, otherConversation, null, 10).items().size());
        } finally {
            release.countDown();
            executor.shutdown();
            assertTrue(executor.getThreadPoolExecutor().awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
            if (otherConversation != 0) {
                jdbc.update("DELETE FROM fan_platform_ai_task WHERE conversation_id = ?", otherConversation);
                jdbc.update("DELETE FROM fan_platform_message WHERE conversation_id = ?", otherConversation);
                jdbc.update("DELETE FROM fan_platform_conversation WHERE id = ?", otherConversation);
            }
        }
    }

    @Test
    void fanCanTransferOwnConversationOnlyAndRepeatTheRequest() {
        var sent = fanSupport.send(fan, conversation, messageKey(), "Need a person.");
        var otherFan = new LoginUser(9603L, "other-fan", UserRole.FAN);
        assertThrows(ResponseStatusException.class, () -> fanSupport.handoff(otherFan, conversation));
        assertEquals("WAITING_AGENT", fanSupport.handoff(fan, conversation).status());
        assertEquals("WAITING_AGENT", fanSupport.handoff(fan, conversation).status());
        assertEquals("WAITING_AGENT", fanSupport.open(fan, null).status());
        assertEquals("CANCELLED", taskStatus(sent.id()));
        var history = fanSupport.messages(fan, conversation, null, 10).items();
        assertEquals(2, history.size());
        assertEquals("HANDOFF", history.get(0).senderType());
        assertEquals("已转人工，等待客服接入", history.get(0).body());
    }

    private String taskStatus(long messageId) {
        return jdbc.queryForObject("SELECT status FROM fan_platform_ai_task WHERE fan_message_id = ?",
                String.class, messageId);
    }

    private void makeDue(long messageId) {
        jdbc.update("""
                UPDATE fan_platform_ai_task SET due_at = TIMESTAMPADD(SECOND, -5, CURRENT_TIMESTAMP(6))
                WHERE fan_message_id = ?
                """, messageId);
    }

    private String messageKey() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
