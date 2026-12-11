package com.album.last.support.platform;

import com.album.last.auth.LoginUser;
import com.album.last.notification.realtime.NotificationCreated;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.deepseek.platform.replies.enabled=false")
@RecordApplicationEvents
class FanPlatformSupportFlowTest {

    private static final String BASE = "/api/fan/platform-conversations";
    private static final String ADMIN_BASE = "/api/admin/fan-support";
    private static final Pattern PLATFORM_DDL = Pattern.compile(
            "(?s)(CREATE TABLE IF NOT EXISTS fan_platform_.*?\\)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;");

    @Autowired private WebApplicationContext context;
    @Autowired private OrderRepository orders;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private ApplicationEvents applicationEvents;

    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String migration = Files.readString(Path.of("sql", "last-required-schema.sql"));
        var ddl = PLATFORM_DDL.matcher(migration);
        int tables = 0;
        while (ddl.find()) {
            jdbc.execute(ddl.group(1));
            tables++;
        }
        assertEquals(4, tables);
        var assignmentColumn = Pattern.compile(
                "ALTER TABLE fan_platform_conversation\\s+ADD COLUMN assigned_admin_id BIGINT NULL AFTER status")
                .matcher(migration);
        assertTrue(assignmentColumn.find());
        jdbc.execute(assignmentColumn.group().replace("ADD COLUMN", "ADD COLUMN IF NOT EXISTS"));
    }

    @Test
    void reusesOrdinaryAndOrderConversationsAndEnforcesOwnership() throws Exception {
        long fan = 9011;
        long other = 9012;
        long orderId = createOrder(fan);
        long ordinary = responseId(open(fan, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WAITING_AGENT")));
        long linked = responseId(open(fan, orderId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderId").value((int) orderId)));

        open(fan, null).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value((int) ordinary));
        open(fan, orderId).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value((int) linked));
        open(other, orderId).andExpect(status().isNotFound());
        mvc.perform(get(BASE).with(asFan(fan))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2));
        mvc.perform(get(BASE).with(asFan(other))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(get(BASE + "/" + linked).with(asFan(other))).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/" + linked + "/messages").with(asFan(other))).andExpect(status().isNotFound());
        send(other, linked, "1".repeat(32), "other user's thread").andExpect(status().isNotFound());
    }

    @Test
    void persistsMessagesDeduplicatesRetriesAndKeepsTheReadCursorMonotonic() throws Exception {
        long fan = 9021;
        long conversation = responseId(open(fan, null).andExpect(status().isOk()));
        String firstKey = "a".repeat(32);
        long first = responseId(send(fan, conversation, firstKey, "  first  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.body").value("first")));
        send(fan, conversation, firstKey.toUpperCase(Locale.ROOT), "first")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value((int) first));
        send(fan, conversation, firstKey, "different").andExpect(status().isConflict());
        long second = responseId(send(fan, conversation, "b".repeat(32), "second").andExpect(status().isOk()));
        send(fan, conversation, "invalid", "invalid").andExpect(status().isBadRequest());

        String messages = BASE + "/" + conversation + "/messages";
        mvc.perform(get(messages).param("size", "1").with(asFan(fan))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value((int) second))
                .andExpect(jsonPath("$.data.hasMore").value(true));
        mvc.perform(get(messages).param("beforeId", Long.toString(second)).with(asFan(fan)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value((int) first));

        markRead(fan, conversation, second).andExpect(status().isOk());
        markRead(fan, conversation, first).andExpect(status().isOk());
        long other = responseId(open(fan, createOrder(fan)).andExpect(status().isOk()));
        markRead(fan, other, second).andExpect(status().isNotFound());
        assertEquals(second, jdbc.queryForObject("""
                SELECT last_read_message_id FROM fan_platform_read_cursor
                WHERE conversation_id = ? AND reader_type = 'FAN' AND reader_id = ?
                """, Long.class, conversation, fan));
    }

    @Test
    void concurrentRetriesPersistOneMessage() throws Exception {
        long fan = 9031;
        long conversation = responseId(open(fan, null).andExpect(status().isOk()));
        String key = "c".repeat(32);
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                start.await();
                return responseId(send(fan, conversation, key, "retry").andExpect(status().isOk()));
            });
            var second = executor.submit(() -> {
                start.await();
                return responseId(send(fan, conversation, key, "retry").andExpect(status().isOk()));
            });
            start.countDown();
            assertEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM fan_platform_message WHERE conversation_id = ?
                """, Integer.class, conversation));
    }

    @Test
    void platformSharesTheWaitingReadCursorAndOnlyCountsAssignedMessagesForTheirOwner() throws Exception {
        long fan = 9041;
        long owner = 9042;
        long other = 9043;
        long orderId = createOrder(fan);
        long conversation = responseId(open(fan, orderId).andExpect(status().isOk()));
        long ordinary = responseId(open(fan, null).andExpect(status().isOk()));
        long ownerBaseline = unread(owner);
        long otherBaseline = unread(other);
        long first = responseId(send(fan, conversation, "d".repeat(32), "first question").andExpect(status().isOk()));
        long latest = responseId(send(fan, conversation, "e".repeat(32), "follow-up").andExpect(status().isOk()));

        mvc.perform(get(ADMIN_BASE + "/conversations").param("size", "1").with(asAdmin(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value((int) conversation))
                .andExpect(jsonPath("$.data.items[0].fanId").value((int) fan))
                .andExpect(jsonPath("$.data.items[0].orderId").value((int) orderId))
                .andExpect(jsonPath("$.data.items[0].latestMessage").value("follow-up"))
                .andExpect(jsonPath("$.data.items[0].unreadCount").value(2))
                .andExpect(jsonPath("$.data.hasMore").value(true));
        assertEquals(ownerBaseline + 2, unread(owner));
        assertEquals(otherBaseline + 2, unread(other));
        adminRead(owner, ordinary, latest).andExpect(status().isNotFound());
        adminRead(owner, conversation, latest).andExpect(status().isOk());
        adminRead(other, conversation, first).andExpect(status().isOk());
        assertEquals(ownerBaseline, unread(owner));
        assertEquals(otherBaseline, unread(other));

        adminAction(owner, conversation, "claim").andExpect(status().isOk());
        long next = responseId(send(fan, conversation, "f".repeat(32), "one more").andExpect(status().isOk()));
        assertEquals(ownerBaseline + 1, unread(owner));
        assertEquals(otherBaseline, unread(other));
        adminRead(other, conversation, next).andExpect(status().isConflict());
        adminRead(owner, conversation, next).andExpect(status().isOk());
        assertEquals(ownerBaseline, unread(owner));
    }

    @Test
    void onlyOneAdministratorCanClaimAndWriteToAConversation() throws Exception {
        long fan = 9051;
        long firstAdmin = 9052;
        long secondAdmin = 9053;
        long conversation = responseId(open(fan, null).andExpect(status().isOk()));
        String key = "a1".repeat(16);
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        int firstStatus;
        int secondStatus;
        try {
            var first = executor.submit(() -> {
                start.await();
                return adminAction(firstAdmin, conversation, "claim").andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                start.await();
                return adminAction(secondAdmin, conversation, "claim").andReturn().getResponse().getStatus();
            });
            start.countDown();
            firstStatus = first.get(10, TimeUnit.SECONDS);
            secondStatus = second.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
        assertEquals(Set.of(200, 409), Set.copyOf(List.of(firstStatus, secondStatus)));
        long owner = firstStatus == 200 ? firstAdmin : secondAdmin;
        long other = firstStatus == 200 ? secondAdmin : firstAdmin;
        adminAction(owner, conversation, "claim").andExpect(status().isOk());
        adminAction(other, conversation, "release").andExpect(status().isConflict());
        adminReply(other, conversation, key, "unauthorized").andExpect(status().isConflict());
        mvc.perform(get(ADMIN_BASE + "/conversations/" + conversation).with(asAdmin(other)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.assignedAdminId").value((int) owner))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));
        mvc.perform(post(ADMIN_BASE + "/conversations/" + conversation + "/claim").with(asFan(fan)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ADMIN_BASE + "/unread-count").with(asFan(fan)))
                .andExpect(status().isForbidden());
    }

    @Test
    void releasingToAiKeepsTheConversationWritableAndAllowsHumanTakeoverAgain() throws Exception {
        long fan = 9061;
        long owner = 9062;
        long replacement = 9063;
        long orderId = createOrder(fan);
        long conversation = responseId(open(fan, orderId).andExpect(status().isOk()));
        long unreadBaseline = unread(owner);
        long question = responseId(send(fan, conversation, "1b".repeat(16), "where is my refund?")
                .andExpect(status().isOk()));
        String key = "2c".repeat(16);
        adminReply(owner, conversation, key, "checking").andExpect(status().isConflict());
        adminAction(owner, conversation, "claim").andExpect(status().isOk());
        adminReply(owner, conversation, "invalid", "checking").andExpect(status().isBadRequest());
        long reply = responseId(adminReply(owner, conversation, key, "checking").andExpect(status().isOk()));
        adminReply(owner, conversation, key, " checking ").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value((int) reply));
        adminReply(owner, conversation, key, "changed").andExpect(status().isConflict());
        assertEquals(1, applicationEvents.stream(NotificationCreated.class)
                .filter(event -> Long.valueOf(conversation).equals(event.platformConversationId())
                        && Long.valueOf(fan).equals(event.userId()))
                .count());
        mvc.perform(get(BASE + "/unread-count").with(asFan(fan))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(1));
        mvc.perform(get(BASE + "/unread-count").with(asFan(replacement))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(0));
        markRead(fan, conversation, reply).andExpect(status().isOk());
        mvc.perform(get(BASE + "/unread-count").with(asFan(fan))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(0));
        mvc.perform(get(BASE + "/" + conversation + "/messages").with(asFan(fan)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(3))
                .andExpect(jsonPath("$.data.items[0].senderType").value("ADMIN"))
                .andExpect(jsonPath("$.data.items[0].body").value("checking"));
        mvc.perform(get(ADMIN_BASE + "/conversations/" + conversation + "/messages")
                        .with(asAdmin(owner)).param("beforeId", Long.toString(reply)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].senderType").value("HANDOFF"))
                .andExpect(jsonPath("$.data.items[0].body").value("人工客服已接入"))
                .andExpect(jsonPath("$.data.items[1].id").value((int) question));

        adminAction(owner, conversation, "release").andExpect(status().isOk());
        adminAction(owner, conversation, "close").andExpect(status().isOk());
        adminReply(owner, conversation, key, "checking").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value((int) reply));
        adminReply(owner, conversation, "3c".repeat(16), "new reply").andExpect(status().isConflict());
        send(fan, conversation, "6f".repeat(16), "new question").andExpect(status().isOk());
        assertEquals(unreadBaseline, unread(owner));
        mvc.perform(get(BASE + "/" + conversation).with(asFan(fan))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AI_ACTIVE"));
        open(fan, orderId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value((int) conversation))
                .andExpect(jsonPath("$.data.status").value("AI_ACTIVE"));
        mvc.perform(get(ADMIN_BASE + "/conversations/" + conversation).with(asAdmin(replacement)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.assignedAdminId").doesNotExist());
        adminAction(replacement, conversation, "claim").andExpect(status().isOk());
        adminAction(owner, conversation, "release").andExpect(status().isConflict());
        mvc.perform(get(BASE + "/" + conversation + "/messages").with(asFan(fan)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(6))
                .andExpect(jsonPath("$.data.items[0].body").value("人工客服已接入"))
                .andExpect(jsonPath("$.data.items[2].senderType").value("HANDOFF"))
                .andExpect(jsonPath("$.data.items[2].body").value("已切回 AI 客服"));
    }

    @Test
    void legacyClosedConversationAcceptsMessagesWithoutReopeningOrMigrating() throws Exception {
        long fan = 9071;
        long owner = 9072;
        long conversation = responseId(open(fan, null).andExpect(status().isOk()));
        jdbc.update("""
                UPDATE fan_platform_conversation SET status = 'CLOSED', assigned_admin_id = ? WHERE id = ?
                """, owner, conversation);

        mvc.perform(get(BASE + "/" + conversation).with(asFan(fan))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AI_ACTIVE"));
        mvc.perform(get(ADMIN_BASE + "/conversations/" + conversation).with(asAdmin(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AI_ACTIVE"))
                .andExpect(jsonPath("$.data.assignedAdminId").doesNotExist());
        send(fan, conversation, "7f".repeat(16), "continue here").andExpect(status().isOk());
        assertEquals("AI_ACTIVE", jdbc.queryForObject(
                "SELECT status FROM fan_platform_conversation WHERE id = ?", String.class, conversation));
        mvc.perform(get(BASE + "/" + conversation + "/messages").with(asFan(fan)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].body").value("continue here"));
    }

    private long unread(long adminId) throws Exception {
        String response = mvc.perform(get(ADMIN_BASE + "/unread-count").with(asAdmin(adminId)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").path("unreadCount").asLong();
    }

    private ResultActions adminAction(long adminId, long conversation, String action) throws Exception {
        return mvc.perform(post(ADMIN_BASE + "/conversations/" + conversation + "/" + action).with(asAdmin(adminId)));
    }

    private ResultActions adminRead(long adminId, long conversation, long message) throws Exception {
        return mvc.perform(post(ADMIN_BASE + "/conversations/" + conversation + "/read")
                .with(asAdmin(adminId)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AdminFanSupportController.ReadMessage(message))));
    }

    private ResultActions adminReply(long adminId, long conversation, String key, String body) throws Exception {
        return mvc.perform(post(ADMIN_BASE + "/conversations/" + conversation + "/messages")
                .with(asAdmin(adminId)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AdminFanSupportController.ReplyMessage(key, body))));
    }

    @Test
    void listMarksOnlyUnreadReplyConversationsAndClearsEachIndependently() throws Exception {
        long fan = 9071L;
        long otherFan = 9072L;
        long ordinary = responseId(open(fan, null).andExpect(status().isOk()));
        long orderChat = responseId(open(fan, createOrder(fan)).andExpect(status().isOk()));
        long emptyChat = responseId(open(fan, createOrder(fan)).andExpect(status().isOk()));
        long foreign = responseId(open(otherFan, null).andExpect(status().isOk()));
        send(fan, emptyChat, "e1".repeat(16), "only my own question").andExpect(status().isOk());

        for (long conversation : List.of(ordinary, orderChat, foreign)) {
            jdbc.update("""
                    INSERT INTO fan_platform_message (conversation_id, sender_type, sender_id, client_message_id, body)
                    VALUES (?, ?, 0, ?, 'reply')
                    """, conversation, conversation == orderChat ? "ADMIN" : "AI", "e2".repeat(16));
        }

        assertEquals(java.util.Map.of(ordinary, true, orderChat, true, emptyChat, false), fanUnreadFlags(fan));
        Long readId = jdbc.queryForObject("SELECT MAX(id) FROM fan_platform_message WHERE conversation_id = ?",
                Long.class, orderChat);
        markRead(fan, orderChat, readId).andExpect(status().isOk());
        assertEquals(java.util.Map.of(ordinary, true, orderChat, false, emptyChat, false), fanUnreadFlags(fan));
    }

    private java.util.Map<Long, Boolean> fanUnreadFlags(long fan) throws Exception {
        var response = mvc.perform(get(BASE).with(asFan(fan))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        var flags = new java.util.HashMap<Long, Boolean>();
        for (var item : json.readTree(response).path("data").path("items")) {
            assertTrue(item.has("hasUnreadReply"));
            flags.put(item.path("id").asLong(), item.path("hasUnreadReply").asBoolean());
        }
        return flags;
    }

    private ResultActions open(long fan, Long order) throws Exception {
        return mvc.perform(post(BASE).with(asFan(fan)).contentType(MediaType.APPLICATION_JSON)
                .content(order == null ? "{}" : "{\"orderId\":" + order + "}"));
    }

    private ResultActions send(long fan, long conversation, String key, String body) throws Exception {
        return mvc.perform(post(BASE + "/" + conversation + "/messages").with(asFan(fan))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new FanPlatformSupportController.SendMessage(key, body))));
    }

    private ResultActions markRead(long fan, long conversation, long message) throws Exception {
        return mvc.perform(post(BASE + "/" + conversation + "/read").with(asFan(fan))
                .contentType(MediaType.APPLICATION_JSON).content("{\"messageId\":" + message + "}"));
    }

    private long responseId(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
    }

    private long createOrder(long fan) {
        var order = new OrderEntity();
        order.setOrderNo(UUID.randomUUID().toString());
        order.setActivityId(1L);
        order.setAlbumId(1L);
        order.setMerchantId(1L);
        order.setUserId(fan);
        order.setUnitPrice(BigDecimal.ONE);
        order.setTotalAmount(BigDecimal.ONE);
        order.setPaymentDeadline(LocalDateTime.now().plusMinutes(10));
        return orders.saveAndFlush(order).getId();
    }

    private RequestPostProcessor asFan(long fan) {
        return asUser(fan, UserRole.FAN);
    }

    private RequestPostProcessor asAdmin(long admin) {
        return asUser(admin, UserRole.ADMIN);
    }

    private RequestPostProcessor asUser(long id, UserRole role) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
        var principal = new LoginUser(id, role.name() + "-" + id, role);
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, authorities));
    }
}
