package com.album.last.order.controller;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.OrderSource;
import com.album.last.order.followup.DeferredClosePlanner;
import com.album.last.order.followup.OrderFollowupCause;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.refund.RefundActorType;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestEventEntity;
import com.album.last.order.refund.RefundRequestEventRepository;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.refund.RefundRequestStatus;
import com.album.last.user.UserEntity;
import com.album.last.user.UserRepository;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class RefundRequestFlowTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ActivityRepository activities;
    @Autowired private OrderRepository orders;
    @Autowired private RefundRequestRepository requests;
    @Autowired private RefundRequestEventRepository events;
    @Autowired private MerchantRepository merchants;
    @Autowired private OrderFollowupTaskRepository followups;
    @Autowired private DeferredClosePlanner planner;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void submissionAndLegacyRetryKeepOrderPaidAndShowTheSameRequestAfterRefresh() throws Exception {
        OrderEntity order = createOrder(811L, OrderStatus.PAID, 40);
        submit(order, "refund-requests", 811L, UserRole.FAN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_MERCHANT"));

        RefundRequestEntity request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();
        ActivityEntity activity = activities.findById(order.getActivityId()).orElseThrow();
        activity.setSaleEndTime(LocalDateTime.now().plusMinutes(1));
        activities.saveAndFlush(activity);

        submit(order, "refund", 811L, UserRole.FAN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(request.getId().intValue()));
        assertSingleSubmission(order, request);
        assertEquals("changed my mind", request.getReason());
        assertEquals(request.getAppliedAt().plusHours(24), request.getRemindAfter());
        assertEquals(request.getAppliedAt().plusHours(72), request.getExpireAt());

        mvc.perform(get("/api/fan/orders").with(asUser(811L, UserRole.FAN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("PAID"))
                .andExpect(jsonPath("$.data[0].canRefund").value(false))
                .andExpect(jsonPath("$.data[0].refundRequest.id").value(request.getId().intValue()))
                .andExpect(jsonPath("$.data[0].refundRequest.status").value("PENDING_MERCHANT"));
    }

    @Test
    void invalidSubmissionsDoNotCreateRequests() throws Exception {
        OrderEntity paid = createOrder(821L, OrderStatus.PAID, 40);
        OrderEntity unpaid = createOrder(821L, OrderStatus.PENDING_PAYMENT, 40);
        OrderEntity tooLate = createOrder(821L, OrderStatus.PAID, 1);

        submit(paid, "refund-requests", 822L, UserRole.FAN).andExpect(status().isForbidden());
        submit(paid, "refund", 821L, UserRole.MERCHANT).andExpect(status().isForbidden());
        submit(unpaid, "refund-requests", 821L, UserRole.FAN).andExpect(status().isConflict());
        submit(tooLate, "refund-requests", 821L, UserRole.FAN).andExpect(status().isConflict());

        for (OrderEntity order : List.of(paid, unpaid, tooLate)) {
            assertTrue(requests.findFirstByOrderIdOrderByIdDesc(order.getId()).isEmpty());
        }
    }

    @Test
    void concurrentSubmissionsThroughBothRoutesShareOneRequest() throws Exception {
        OrderEntity order = createOrder(831L, OrderStatus.PAID, 40);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var current = executor.submit(() -> {
                start.await();
                return submit(order, "refund-requests", 831L, UserRole.FAN)
                        .andExpect(status().isOk());
            });
            var legacy = executor.submit(() -> {
                start.await();
                return submit(order, "refund", 831L, UserRole.FAN).andExpect(status().isOk());
            });
            start.countDown();
            var currentResponse = current.get(10, TimeUnit.SECONDS);
            var legacyResponse = legacy.get(10, TimeUnit.SECONDS);
            RefundRequestEntity request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();
            currentResponse.andExpect(jsonPath("$.data.id").value(request.getId().intValue()));
            legacyResponse.andExpect(jsonPath("$.data.id").value(request.getId().intValue()));
            assertSingleSubmission(order, request);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void merchantCanApproveOnceAfterSaleEndsButCannotAccessAnotherMerchantsRequest() throws Exception {
        MerchantEntity merchant = createMerchant(850L);
        createMerchant(852L);
        OrderEntity order = createOrder(851L, OrderStatus.PAID, 40, merchant.getId());
        order.setSource(OrderSource.WAITLIST);
        orders.saveAndFlush(order);
        submit(order, "refund-requests", 851L, UserRole.FAN).andExpect(status().isOk());
        RefundRequestEntity request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();

        mvc.perform(get("/api/merchant/refund-requests").param("status", "PENDING_MERCHANT")
                        .with(asUser(850L, UserRole.MERCHANT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].orderNo").value(order.getOrderNo()));
        mvc.perform(get("/api/merchant/refund-requests").with(asUser(852L, UserRole.MERCHANT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        decide(request.getId(), 852L, "APPROVE", "").andExpect(status().isNotFound());

        ActivityEntity activity = activities.findById(order.getActivityId()).orElseThrow();
        activity.setStatus(ActivityStatus.FINISHED);
        activity.setSaleEndTime(LocalDateTime.now().minusMinutes(1));
        activities.saveAndFlush(activity);

        for (int retry = 0; retry < 2; retry++) {
            decide(request.getId(), 850L, "APPROVE", "")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("REFUNDED"));
        }

        assertEquals(OrderStatus.REFUNDED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertRefundSurvivesFailedPlanning(order, request);
        assertEquals(List.of(
                        RefundRequestEventEntity.EventType.SUBMITTED,
                        RefundRequestEventEntity.EventType.MERCHANT_APPROVED,
                        RefundRequestEventEntity.EventType.REFUNDED),
                events.findAllByRefundRequestIdOrderByIdAsc(request.getId()).stream()
                        .map(RefundRequestEventEntity::getEventType).toList());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from notification where user_id = ? and type = 'REFUND_REVIEW_RESULT'",
                Integer.class, 851L));
        mvc.perform(get("/api/admin/refund-reviews/history").param("orderNo", order.getOrderNo())
                        .with(asUser(853L, UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void merchantRejectionRequiresAReasonAndLeavesTheOrderPaid() throws Exception {
        MerchantEntity merchant = createMerchant(860L);
        OrderEntity order = createOrder(861L, OrderStatus.PAID, 40, merchant.getId());
        submit(order, "refund-requests", 861L, UserRole.FAN).andExpect(status().isOk());
        RefundRequestEntity request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();

        decide(request.getId(), 860L, "REJECT", "   ").andExpect(status().isBadRequest());
        decide(request.getId(), 860L, "REJECT", "申请资料不全")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("MERCHANT_REJECTED"));
        decide(request.getId(), 860L, "APPROVE", "").andExpect(status().isConflict());

        mvc.perform(get("/api/fan/orders").with(asUser(861L, UserRole.FAN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("PAID"))
                .andExpect(jsonPath("$.data[0].canRefund").value(false))
                .andExpect(jsonPath("$.data[0].refundRequest.decisionReason").value("申请资料不全"));
        assertTrue(followups.findBySourceOrderId(order.getId()).isEmpty());
    }

    @Test
    void pendingRemindersAreMerchantScopedAndSortedBeforePagination() throws Exception {
        var merchant = createMerchant(8750L);
        createMerchant(8751L);
        var fanId = 8752L;
        var early = createOrder(fanId, OrderStatus.PAID, 40, merchant.getId());
        var later = createOrder(fanId, OrderStatus.PAID, 40, merchant.getId());
        var ordinary = createOrder(fanId, OrderStatus.PAID, 40, merchant.getId());
        for (var order : List.of(early, later, ordinary)) {
            submit(order, "refund-requests", fanId, UserRole.FAN).andExpect(status().isOk());
        }
        String listUrl = "/api/merchant/refund-requests";
        String reminderUrl = listUrl + "/pending-reminder";
        var owner = asUser(8750L, UserRole.MERCHANT);
        mvc.perform(get(reminderUrl).with(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.hasPendingReminders").value(false));
        var earlyRequest = requests.findFirstByOrderIdOrderByIdDesc(early.getId()).orElseThrow();
        var laterRequest = requests.findFirstByOrderIdOrderByIdDesc(later.getId()).orElseThrow();
        var now = LocalDateTime.now();
        earlyRequest.setRemindedAt(now.minusMinutes(5));
        laterRequest.setRemindedAt(now);
        requests.saveAllAndFlush(List.of(earlyRequest, laterRequest));

        mvc.perform(get(reminderUrl).with(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.hasPendingReminders").value(true));
        mvc.perform(get(reminderUrl).with(asUser(8751L, UserRole.MERCHANT)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.hasPendingReminders").value(false));
        mvc.perform(get(listUrl).param("size", "1").with(owner))
                .andExpect(jsonPath("$.data.items[0].orderNo").value(early.getOrderNo()));
        mvc.perform(get(listUrl).param("size", "1").param("page", "1").with(owner))
                .andExpect(jsonPath("$.data.items[0].orderNo").value(later.getOrderNo()));

        decide(earlyRequest.getId(), 8750L, "REJECT", "不符合条件").andExpect(status().isOk());
        mvc.perform(get(reminderUrl).with(owner))
                .andExpect(jsonPath("$.data.hasPendingReminders").value(true));
        decide(laterRequest.getId(), 8750L, "APPROVE", "").andExpect(status().isOk());
        mvc.perform(get(reminderUrl).with(owner))
                .andExpect(jsonPath("$.data.hasPendingReminders").value(false));
        mvc.perform(get(listUrl).with(owner))
                .andExpect(jsonPath("$.data.items[0].orderNo").value(ordinary.getOrderNo()))
                .andExpect(jsonPath("$.data.items[1].remindedAt").isNotEmpty());
    }

    @Test
    void overdueRefundRequiresFanInterventionBeforeAdminCanApproveItOnce() throws Exception {
        var merchant = createMerchant(8760L);
        var order = createOrder(8761L, OrderStatus.PAID, 40, merchant.getId());
        order.setSource(OrderSource.WAITLIST);
        orders.saveAndFlush(order);
        submit(order, "refund-requests", 8761L, UserRole.FAN).andExpect(status().isOk());
        var request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();
        String migration = java.nio.file.Files.readString(java.nio.file.Path.of("sql", "last-required-schema.sql"));
        var conversationTable = java.util.regex.Pattern.compile(
                "(?s)(CREATE TABLE IF NOT EXISTS fan_platform_conversation .*?\\)) ENGINE=InnoDB").matcher(migration);
        assertTrue(conversationTable.find());
        jdbc.execute(conversationTable.group(1));
        var admin = new UserEntity();
        admin.setUsername("refund-admin-" + UUID.randomUUID());
        admin.setPassword("test");
        admin.setRole(UserRole.ADMIN);
        users.saveAndFlush(admin);
        mvc.perform(post("/api/fan/platform-conversations").with(asUser(8761L, UserRole.FAN))
                .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":" + order.getId() + "}"))
                .andExpect(status().isOk());
        Long chat = jdbc.queryForObject("select id from fan_platform_conversation where fan_id=? and order_id=?",
                Long.class, 8761L, order.getId());
        String apply = "/api/fan/platform-conversations/" + chat + "/refund-intervention";
        String chatUrl = "/api/fan/platform-conversations/" + chat;
        String approve = "/api/admin/refund-reviews/" + request.getId() + "/approve";
        mvc.perform(get(chatUrl).with(asUser(8761L, UserRole.FAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundAction.eligibility").value("WAITING_MERCHANT"));
        mvc.perform(post(apply).with(asUser(8761L, UserRole.FAN))).andExpect(status().isConflict());
        mvc.perform(post(approve).with(asUser(admin.getId(), UserRole.ADMIN))).andExpect(status().isConflict());
        assertEquals(RefundRequestStatus.PENDING_MERCHANT, requests.findById(request.getId()).orElseThrow().getStatus());

        jdbc.update("update refund_request set expire_at = ?, reminded_at = ? where id = ?",
                LocalDateTime.now().minusMinutes(1), LocalDateTime.now().minusHours(1), request.getId());
        mvc.perform(get(chatUrl).with(asUser(8761L, UserRole.FAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundAction.eligibility").value("CAN_INTERVENE"));
        mvc.perform(post(apply).with(asUser(8763L, UserRole.FAN))).andExpect(status().isNotFound());
        mvc.perform(post(apply).with(asUser(8761L, UserRole.FAN))).andExpect(status().isOk());
        mvc.perform(post(apply).with(asUser(8761L, UserRole.FAN))).andExpect(status().isOk());
        decide(request.getId(), 8760L, "APPROVE", "").andExpect(status().isConflict());
        for (long recipient : List.of(admin.getId(), 8760L)) {
            assertEquals(1, jdbc.queryForObject("select count(*) from notification where user_id=? and type='REFUND_TRANSFER' and content like ?",
                    Integer.class, recipient, "%" + order.getOrderNo() + "%"));
        }
        mvc.perform(get("/api/admin/refund-transfer-notices").with(asUser(admin.getId(), UserRole.ADMIN)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].type").value("REFUND_TRANSFER"));
        mvc.perform(get("/api/merchant/refund-transfer-notices").with(asUser(8760L, UserRole.MERCHANT)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].type").value("REFUND_TRANSFER"));
        assertEquals(RefundRequestStatus.PLATFORM_REVIEW, requests.findById(request.getId()).orElseThrow().getStatus());
        assertEquals(OrderStatus.PAID, orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(List.of(RefundRequestEventEntity.EventType.SUBMITTED,
                        RefundRequestEventEntity.EventType.APPEALED),
                events.findAllByRefundRequestIdOrderByIdAsc(request.getId()).stream()
                        .map(RefundRequestEventEntity::getEventType).toList());

        mvc.perform(get("/api/admin/refund-reviews").with(asUser(8760L, UserRole.MERCHANT)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/refund-reviews").with(asUser(8762L, UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].orderNo").value(order.getOrderNo()))
                .andExpect(jsonPath("$.data.items[0].orderStatus").value("PAID"));
        mvc.perform(get("/api/merchant/refund-requests/pending-reminder").with(asUser(8760L, UserRole.MERCHANT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasPendingReminders").value(false));

        mvc.perform(post(approve).with(asUser(8760L, UserRole.MERCHANT))).andExpect(status().isForbidden());
        mvc.perform(post(approve).with(asUser(8761L, UserRole.FAN))).andExpect(status().isForbidden());
        for (int retry = 0; retry < 2; retry++) {
            mvc.perform(post(approve).with(asUser(admin.getId(), UserRole.ADMIN))).andExpect(status().isOk());
        }

        var approved = requests.findById(request.getId()).orElseThrow();
        assertEquals(RefundRequestStatus.REFUNDED, approved.getStatus());
        assertEquals(RefundActorType.ADMIN, approved.getDecidedByType());
        assertEquals(admin.getId(), approved.getDecidedByUserId());
        var history = events.findAllByRefundRequestIdOrderByIdAsc(request.getId());
        assertEquals(List.of(RefundRequestEventEntity.EventType.SUBMITTED,
                        RefundRequestEventEntity.EventType.APPEALED, RefundRequestEventEntity.EventType.PLATFORM_APPROVED,
                        RefundRequestEventEntity.EventType.REFUNDED),
                history.stream().map(RefundRequestEventEntity::getEventType).toList());
        assertEquals(admin.getId(), history.get(2).getActorUserId());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from notification where user_id = ? and type = 'REFUND_REVIEW_RESULT'",
                Integer.class, 8761L));
        assertRefundSurvivesFailedPlanning(order, request);

        mvc.perform(get("/api/admin/refund-reviews").with(asUser(admin.getId(), UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/fan/orders").with(asUser(8761L, UserRole.FAN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("REFUNDED"))
                .andExpect(jsonPath("$.data[0].refundRequest.status").value("REFUNDED"));
    }

    @Test
    void merchantCanStillDecideAfter72HoursUntilFanApplies() throws Exception {
        var merchant = createMerchant(8790L);
        var order = createOrder(8791L, OrderStatus.PAID, 40, merchant.getId());
        submit(order, "refund-requests", 8791L, UserRole.FAN).andExpect(status().isOk());
        var request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();
        jdbc.update("update refund_request set expire_at=? where id=?", LocalDateTime.now().minusHours(1), request.getId());
        decide(request.getId(), 8790L, "REJECT", "审核未通过").andExpect(status().isOk());
        assertEquals(RefundRequestStatus.MERCHANT_REJECTED, requests.findById(request.getId()).orElseThrow().getStatus());
    }

    @Test
    void platformRejectionStoresFullReasonAndNotifiesOnceWhileOrderStaysPaid() throws Exception {
        long fanId = 8801L;
        long adminId = 8802L;
        var order = createOrder(fanId, OrderStatus.PAID, 40);
        submit(order, "refund-requests", fanId, UserRole.FAN).andExpect(status().isOk());
        var request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();
        String reason = "申请材料不足".repeat(83) + "待核";
        assertEquals(500, reason.length());

        rejectAs(request.getId(), adminId, UserRole.ADMIN, reason).andExpect(status().isConflict());
        request.setStatus(RefundRequestStatus.PLATFORM_REVIEW);
        requests.saveAndFlush(request);

        rejectAs(request.getId(), fanId, UserRole.FAN, reason).andExpect(status().isForbidden());
        rejectAs(request.getId(), 8803L, UserRole.MERCHANT, reason).andExpect(status().isForbidden());
        rejectAs(request.getId(), adminId, UserRole.ADMIN, "   ").andExpect(status().isBadRequest());
        rejectAs(request.getId(), adminId, UserRole.ADMIN, reason + "多").andExpect(status().isBadRequest());
        assertEquals(RefundRequestStatus.PLATFORM_REVIEW,
                requests.findById(request.getId()).orElseThrow().getStatus());

        rejectAs(request.getId(), adminId, UserRole.ADMIN, " " + reason + " ").andExpect(status().isOk());
        rejectAs(request.getId(), adminId, UserRole.ADMIN, reason).andExpect(status().isOk());
        rejectAs(request.getId(), adminId, UserRole.ADMIN, "另一条理由").andExpect(status().isConflict());
        mvc.perform(post("/api/admin/refund-reviews/{id}/approve", request.getId())
                .with(asUser(adminId, UserRole.ADMIN))).andExpect(status().isConflict());

        var rejected = requests.findById(request.getId()).orElseThrow();
        assertEquals(RefundRequestStatus.PLATFORM_REJECTED, rejected.getStatus());
        assertEquals(RefundActorType.ADMIN, rejected.getDecidedByType());
        assertEquals(adminId, rejected.getDecidedByUserId());
        assertEquals(reason, rejected.getDecisionReason());

        var history = events.findAllByRefundRequestIdOrderByIdAsc(request.getId());
        assertEquals(List.of(RefundRequestEventEntity.EventType.SUBMITTED,
                        RefundRequestEventEntity.EventType.PLATFORM_REJECTED),
                history.stream().map(RefundRequestEventEntity::getEventType).toList());
        assertEquals(reason, history.get(1).getNote());
        assertEquals(adminId, history.get(1).getActorUserId());
        assertEquals(List.of(reason), jdbc.queryForList(
                "select content from notification where user_id=? and type='REFUND_REVIEW_RESULT'",
                String.class, fanId));
        assertEquals("平台已拒绝退款（订单 " + order.getOrderNo() + "）", jdbc.queryForObject(
                "select title from notification where user_id=? and type='REFUND_REVIEW_RESULT'",
                String.class, fanId));

        assertTrue(followups.findBySourceOrderId(order.getId()).isEmpty());
        assertNull(orders.findById(order.getId()).orElseThrow().getRefundedAt());
        assertEquals(19, activities.findById(order.getActivityId()).orElseThrow().getAvailableStock());
        mvc.perform(get("/api/admin/refund-reviews").with(asUser(adminId, UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.requestId == %s)]", request.getId()).isEmpty());
        mvc.perform(get("/api/fan/orders").with(asUser(fanId, UserRole.FAN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("PAID"))
                .andExpect(jsonPath("$.data[0].refundRequest.status").value("PLATFORM_REJECTED"))
                .andExpect(jsonPath("$.data[0].refundRequest.decisionReason").value(reason));
    }

    @Test
    void concurrentPlatformApprovalAndRejectionCommitOnlyOneDecision() throws Exception {
        long fanId = 8811L;
        var order = createOrder(fanId, OrderStatus.PAID, 40);
        submit(order, "refund-requests", fanId, UserRole.FAN).andExpect(status().isOk());
        var request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();
        request.setStatus(RefundRequestStatus.PLATFORM_REVIEW);
        requests.saveAndFlush(request);

        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        int approveStatus;
        int rejectStatus;
        try {
            var approval = executor.submit(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/admin/refund-reviews/{id}/approve", request.getId())
                        .with(asUser(8812L, UserRole.ADMIN))).andReturn().getResponse().getStatus();
            });
            var rejection = executor.submit(() -> {
                ready.countDown();
                start.await();
                return rejectAs(request.getId(), 8813L, UserRole.ADMIN, "核对后驳回")
                        .andReturn().getResponse().getStatus();
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            approveStatus = approval.get(10, TimeUnit.SECONDS);
            rejectStatus = rejection.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(List.of(200, 409), List.of(approveStatus, rejectStatus).stream().sorted().toList());
        boolean approved = approveStatus == 200;
        assertEquals(approved ? RefundRequestStatus.REFUNDED : RefundRequestStatus.PLATFORM_REJECTED,
                requests.findById(request.getId()).orElseThrow().getStatus());
        assertEquals(approved ? OrderStatus.REFUNDED : OrderStatus.PAID,
                orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(approved, followups.findBySourceOrderId(order.getId()).isPresent());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from notification where user_id=? and type='REFUND_REVIEW_RESULT'",
                Integer.class, fanId));
    }

    @Test
    void platformHistoryReturnsBothDecisionsForTheOrderAcrossPages() throws Exception {
        long fanId = 8821L;
        var order = createOrder(fanId, OrderStatus.PAID, 40);
        var admin = new UserEntity();
        admin.setUsername("history-admin-" + UUID.randomUUID());
        admin.setPassword("test");
        admin.setRole(UserRole.ADMIN);
        users.saveAndFlush(admin);

        var rejected = preparePlatformReview(order, fanId);
        rejectAs(rejected.getId(), admin.getId(), UserRole.ADMIN, "申请材料不足").andExpect(status().isOk());
        var approved = preparePlatformReview(order, fanId);

        String history = "/api/admin/refund-reviews/history";
        var asAdmin = asUser(admin.getId(), UserRole.ADMIN);
        mvc.perform(get(history).param("orderNo", order.getOrderNo()).with(asAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/admin/refund-reviews").param("size", "1").with(asAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].requestId").value(approved.getId()));

        mvc.perform(post("/api/admin/refund-reviews/{id}/approve", approved.getId()).with(asAdmin))
                .andExpect(status().isOk());
        mvc.perform(get(history).param("orderNo", " " + order.getOrderNo() + " ").param("size", "1").with(asAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items[0].requestId").value(approved.getId()))
                .andExpect(jsonPath("$.data.items[0].status").value("REFUNDED"))
                .andExpect(jsonPath("$.data.items[0].reviewerId").value(admin.getId()))
                .andExpect(jsonPath("$.data.items[0].reviewerUsername").value(admin.getUsername()))
                .andExpect(jsonPath("$.data.items[0].decidedAt").isNotEmpty());
        mvc.perform(get(history).param("orderNo", order.getOrderNo()).param("size", "1").param("page", "1").with(asAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].requestId").value(rejected.getId()))
                .andExpect(jsonPath("$.data.items[0].status").value("PLATFORM_REJECTED"))
                .andExpect(jsonPath("$.data.items[0].decisionReason").value("申请材料不足"));

        mvc.perform(get(history).param("orderNo", order.getOrderNo().substring(0, 12)).with(asAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(history).param("orderNo", "X".repeat(41)).with(asAdmin)).andExpect(status().isBadRequest());
        mvc.perform(get(history).with(asUser(fanId, UserRole.FAN))).andExpect(status().isForbidden());
        mvc.perform(get(history).with(asUser(8823L, UserRole.MERCHANT))).andExpect(status().isForbidden());
    }

    @Test
    void merchantRejectionCanBeAppealedBefore72HoursAndBothReasonsSurviveReview() throws Exception {
        long fanId = 8891L;
        long merchantUserId = 8892L;
        var merchant = createMerchant(merchantUserId);
        var order = createOrder(fanId, OrderStatus.PAID, 40, merchant.getId());
        submit(order, "refund-requests", fanId, UserRole.FAN).andExpect(status().isOk());
        var refund = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();
        String merchantReason = "商家核对后拒绝";
        decide(refund.getId(), merchantUserId, "REJECT", merchantReason).andExpect(status().isOk());

        var admin = new UserEntity();
        admin.setUsername("refund-appeal-" + UUID.randomUUID());
        admin.setPassword("test");
        admin.setRole(UserRole.ADMIN);
        users.saveAndFlush(admin);
        var asFan = asUser(fanId, UserRole.FAN);
        var asAdmin = asUser(admin.getId(), UserRole.ADMIN);

        String migration = java.nio.file.Files.readString(java.nio.file.Path.of("sql", "last-required-schema.sql"));
        var table = java.util.regex.Pattern.compile(
                "(?s)(CREATE TABLE IF NOT EXISTS fan_platform_conversation .*?\\)) ENGINE=InnoDB").matcher(migration);
        assertTrue(table.find());
        jdbc.execute(table.group(1));
        String base = "/api/fan/platform-conversations";
        mvc.perform(post(base).with(asFan).contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\":" + order.getId() + "}")).andExpect(status().isOk());
        Long chat = jdbc.queryForObject("SELECT id FROM fan_platform_conversation WHERE fan_id=? AND order_id=?",
                Long.class, fanId, order.getId());
        String detail = base + "/" + chat;
        String apply = detail + "/refund-intervention";
        String requestId = refund.getId().toString();
        var deadline = requests.findById(refund.getId()).orElseThrow().getReviewUntil();

        mvc.perform(get(detail).with(asFan)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundAction.eligibility").value("CAN_APPEAL"))
                .andExpect(jsonPath("$.data.refundAction.appealDeadline").isNotEmpty())
                .andExpect(jsonPath("$.data.refundAction.merchantRejectionReason").value(merchantReason));
        mvc.perform(post(apply).param("requestId", requestId).with(asUser(8893L, UserRole.FAN)))
                .andExpect(status().isNotFound());
        mvc.perform(post(apply).param("requestId", Long.toString(refund.getId() + 1)).with(asFan))
                .andExpect(status().isConflict());

        jdbc.update("UPDATE refund_request SET review_until = ? WHERE id = ?", LocalDateTime.now().minusSeconds(1), refund.getId());
        mvc.perform(get(detail).with(asFan)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundAction.eligibility").value("APPEAL_EXPIRED"));
        mvc.perform(post(apply).param("requestId", requestId).with(asFan)).andExpect(status().isConflict());
        assertEquals(RefundRequestStatus.MERCHANT_REJECTED, requests.findById(refund.getId()).orElseThrow().getStatus());
        jdbc.update("UPDATE refund_request SET review_until = ? WHERE id = ?", deadline, refund.getId());

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(apply).param("requestId", requestId).with(asFan)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.eligibility").value("PLATFORM_REVIEW"));
        }
        assertEquals(1, events.findAllByRefundRequestIdOrderByIdAsc(refund.getId()).stream()
                .filter(event -> event.getEventType() == RefundRequestEventEntity.EventType.APPEALED).count());
        for (long recipient : List.of(merchantUserId, admin.getId())) {
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM notification WHERE user_id=? AND type='REFUND_TRANSFER' AND content LIKE ?",
                    Integer.class, recipient, "%" + order.getOrderNo() + "%"));
        }
        var queue = mvc.perform(get("/api/admin/refund-reviews").with(asAdmin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var items = new com.fasterxml.jackson.databind.ObjectMapper().readTree(queue).required("data").required("items");
        boolean showsMerchantReason = java.util.stream.StreamSupport.stream(items.spliterator(), false)
                .anyMatch(item -> item.path("requestId").asLong() == refund.getId()
                        && merchantReason.equals(item.path("merchantRejectionReason").asText()));
        assertTrue(showsMerchantReason);

        String platformReason = "平台复核后维持拒绝";
        rejectAs(refund.getId(), admin.getId(), UserRole.ADMIN, platformReason).andExpect(status().isOk());
        mvc.perform(get("/api/admin/refund-reviews/history").param("orderNo", order.getOrderNo()).with(asAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].merchantRejectionReason").value(merchantReason))
                .andExpect(jsonPath("$.data.items[0].decisionReason").value(platformReason));
    }

    private RefundRequestEntity preparePlatformReview(OrderEntity order, long fanId) throws Exception {
        submit(order, "refund-requests", fanId, UserRole.FAN).andExpect(status().isOk());
        var request = requests.findFirstByOrderIdOrderByIdDesc(order.getId()).orElseThrow();
        request.setStatus(RefundRequestStatus.PLATFORM_REVIEW);
        return requests.saveAndFlush(request);
    }

    private org.springframework.test.web.servlet.ResultActions rejectAs(
            Long requestId, Long userId, UserRole role, String reason
    ) throws Exception {
        return mvc.perform(post("/api/admin/refund-reviews/{id}/reject", requestId)
                .with(asUser(userId, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reason":"%s"}
                        """.formatted(reason)));
    }

    private org.springframework.test.web.servlet.ResultActions decide(
            Long requestId, Long merchantUserId, String decision, String reason
    ) throws Exception {
        return mvc.perform(post("/api/merchant/refund-requests/{id}/decision", requestId)
                .with(asUser(merchantUserId, UserRole.MERCHANT))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"decision":"%s","reason":"%s"}
                        """.formatted(decision, reason)));
    }

    private MerchantEntity createMerchant(Long userId) {
        MerchantEntity merchant = new MerchantEntity();
        merchant.setUserId(userId);
        merchant.setMerchantName("Refund test merchant");
        merchant.setContactName("Contact");
        merchant.setContactPhone("000");
        merchant.setDescription("Refund integration fixture");
        merchant.setStatus(MerchantStatus.ACTIVE);
        return merchants.saveAndFlush(merchant);
    }

    private org.springframework.test.web.servlet.ResultActions submit(
            OrderEntity order, String route, Long userId, UserRole role
    ) throws Exception {
        return mvc.perform(post("/api/fan/orders/{id}/{route}", order.getId(), route)
                .with(asUser(userId, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"  changed my mind  \"}"));
    }

    private RequestPostProcessor asUser(Long userId, UserRole role) {
        return authentication(new UsernamePasswordAuthenticationToken(
                new LoginUser(userId, "refund-test", role), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name()))
        ));
    }

    private void assertRefundSurvivesFailedPlanning(OrderEntity order, RefundRequestEntity request) {
        var task = followups.findBySourceOrderId(order.getId()).orElseThrow();
        assertEquals(OrderFollowupCause.REFUNDED, task.getPlanningCause());
        assertThrows(IllegalStateException.class, () -> planner.plan(task.getId()));
        assertFalse(followups.findById(task.getId()).orElseThrow().isRedisDone());
        assertEquals(OrderStatus.REFUNDED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(RefundRequestStatus.REFUNDED, requests.findById(request.getId()).orElseThrow().getStatus());
    }

    private void assertSingleSubmission(OrderEntity order, RefundRequestEntity request) {
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from refund_request where order_id = ?", Integer.class, order.getId()));
        assertEquals(RefundRequestStatus.PENDING_MERCHANT, request.getStatus());
        assertEquals(order.getMerchantId(), request.getMerchantId());
        List<RefundRequestEventEntity> history = events.findAllByRefundRequestIdOrderByIdAsc(request.getId());
        assertEquals(1, history.size());
        assertEquals(RefundRequestEventEntity.EventType.SUBMITTED, history.get(0).getEventType());
        assertEquals(RefundActorType.FAN, history.get(0).getActorType());
        assertEquals(order.getUserId(), history.get(0).getActorUserId());
        OrderEntity stored = orders.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.PAID, stored.getStatus());
        assertNull(stored.getRefundedAt());
    }

    private OrderEntity createOrder(Long userId, OrderStatus status, int minutesUntilSaleEnds) {
        return createOrder(userId, status, minutesUntilSaleEnds, 701L);
    }

    private OrderEntity createOrder(Long userId, OrderStatus status, int minutesUntilSaleEnds, Long merchantId) {
        LocalDateTime now = LocalDateTime.now();
        ActivityEntity activity = new ActivityEntity();
        activity.setMerchantId(merchantId);
        activity.setAlbumId(702L);
        activity.setName("Refund test activity");
        activity.setPrice(BigDecimal.TEN);
        activity.setTotalStock(20);
        activity.setAvailableStock(19);
        activity.setPurchaseLimit(1);
        activity.setPaymentTimeoutMinutes(15);
        activity.setSaleStartTime(now.minusHours(1));
        activity.setSaleEndTime(now.plusMinutes(minutesUntilSaleEnds));
        activity.setStatus(ActivityStatus.PUBLISHED);
        activities.saveAndFlush(activity);

        OrderEntity order = new OrderEntity();
        order.setOrderNo(UUID.randomUUID().toString());
        order.setActivityId(activity.getId());
        order.setMerchantId(activity.getMerchantId());
        order.setAlbumId(activity.getAlbumId());
        order.setUserId(userId);
        order.setUnitPrice(BigDecimal.TEN);
        order.setTotalAmount(BigDecimal.TEN);
        order.setStatus(status);
        order.setPaymentDeadline(now.plusMinutes(15));
        return orders.saveAndFlush(order);
    }
}
