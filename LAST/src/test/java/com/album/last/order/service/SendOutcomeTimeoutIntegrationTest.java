package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.*;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.auth.LoginUser;
import com.album.last.order.*;
import com.album.last.order.config.SeckillRabbitConfig;
import com.album.last.order.followup.*;
import com.album.last.order.seckill.*;
import com.album.last.order.seckill.message.SeckillMessage;
import com.album.last.user.UserRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real H2 transactions and private Redis; only delivery and eligibility are simulated. */
@Import(TestRedisConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:send_outcome;MODE=MySQL;DB_CLOSE_DELAY=-1")
class SendOutcomeTimeoutIntegrationTest {
    @MockitoBean RabbitTemplate rabbit;
    @MockitoBean SeckillEligibilityService eligibility;
    @Autowired SeckillService submit;
    @Autowired SeckillOrderService consumer;
    @Autowired SeckillFailureService failures;
    @Autowired OrderTimeoutService timeout;
    @Autowired OrderFollowupWorker worker;
    @Autowired DeferredClosePlanner planner;
    @Autowired ActivityStockService stock;
    @Autowired ActivityRepository activities;
    @Autowired OrderRepository orders;
    @Autowired SeckillRequestRepository requests;
    @Autowired OrderFollowupTaskRepository tasks;
    @Autowired org.springframework.data.redis.core.StringRedisTemplate redis;
    @Autowired ObjectMapper mapper;

    @ParameterizedTest(name="timeout before failed-send return = {0}")
    @ValueSource(booleans={false,true})
    void committedOrderAndLostSendConfirmationReturnStockExactlyOnce(boolean timeoutBeforeFailure) throws Exception {
        var activity=new ActivityEntity();
        activity.setMerchantId(1L); activity.setAlbumId(1L); activity.setName("isolated send outcome");
        activity.setPrice(BigDecimal.ONE); activity.setTotalStock(20); activity.setAvailableStock(20);
        activity.setPurchaseLimit(1); activity.setPaymentTimeoutMinutes(15); activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(LocalDateTime.now().minusHours(1)); activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
        Long id=activities.saveAndFlush(activity).getId();
        stock.initializeStock(id,20);
        var message=new AtomicReference<SeckillMessage>();
        var orderId=new AtomicReference<Long>();
        doAnswer(call -> {
            var sent=mapper.readValue(call.getArgument(2,String.class),SeckillMessage.class);
            message.set(sent);
            assertEquals(SeckillOrderService.CreationResult.DONE,consumer.createOrder(sent));
            var request=requests.findByRequestId(sent.requestId()).orElseThrow();
            orderId.set(request.getOrderId());
            assertEquals(SeckillRequestStatus.SUCCESS,request.getStatus());
            assertEquals(19,stock.getAvailableStock(id));
            if(timeoutBeforeFailure) expireAndProcess(orderId.get());
            throw new IllegalStateException("Simulated lost send confirmation after consumer commit");
        }).when(rabbit).convertAndSend(eq(SeckillRabbitConfig.SECKILL_EXCHANGE),eq(SeckillRabbitConfig.SECKILL_ROUTING_KEY),anyString());
        var error=assertThrows(IllegalStateException.class,() -> submit.seckill(new LoginUser(22L,"isolated-fan",UserRole.FAN),id));
        assertTrue(error.getMessage().contains("lost send confirmation"));
        var sent=message.get(); assertNotNull(sent);
        // Repeat every failure path and message after the order has committed.
        failures.markFailedAndRollback(sent,"repeat failed send");
        failures.markDuplicateAndRollback(sent);
        failures.processExpiredRequest(sent.requestId(),LocalDateTime.now().plusHours(1));
        assertEquals(timeoutBeforeFailure?20:19,stock.getAvailableStock(id));
        if(!timeoutBeforeFailure) expireAndProcess(orderId.get());
        assertFalse(timeout.closeIfExpired(orderId.get()));
        assertEquals(SeckillOrderService.CreationResult.DONE,consumer.createOrder(sent));
        failures.markFailedAndRollback(sent,"late retry");
        failures.markDuplicateAndRollback(sent);
        assertEquals(20,stock.getAvailableStock(id));
        assertEquals(OrderStatus.CLOSED,orders.findById(orderId.get()).orElseThrow().getStatus());
        var saved=requests.findByRequestId(sent.requestId()).orElseThrow();
        assertEquals(SeckillRequestStatus.SUCCESS,saved.getStatus()); assertEquals(orderId.get(),saved.getOrderId());
        assertFalse(redis.hasKey("seckill:request-rollback:"+sent.requestId()));
        assertFalse(redis.hasKey("seckill:duplicate-rollback:"+sent.requestId()));
        assertEquals("1",redis.opsForValue().get("seckill:followup:done:"+orderId.get()));
        assertEquals(0L,redis.opsForSet().size(stock.getPurchasedUsersKey(id)));
        assertEquals(1L,tasks.findAll().stream().filter(t->t.getSourceOrderId().equals(orderId.get())).count());
    }
    @Test void concurrentConsumerAndCompensationHaveOneReservationOutcome() throws Exception {
        var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            for(int iteration=0;iteration<8;iteration++) {
                var activity=new ActivityEntity();
                activity.setMerchantId(1L); activity.setAlbumId(1L); activity.setName("concurrent outcome");
                activity.setPrice(BigDecimal.ONE); activity.setTotalStock(20); activity.setAvailableStock(20);
                activity.setPurchaseLimit(1); activity.setPaymentTimeoutMinutes(15); activity.setStatus(ActivityStatus.PUBLISHED);
                activity.setSaleStartTime(LocalDateTime.now().minusHours(1)); activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
                Long id=activities.saveAndFlush(activity).getId();
                stock.initializeStock(id,20);
                var reservations=new SeckillRedisService(new SeckillRedisKeys(false), redis,stock);
                var message=new SeckillMessage("race-"+java.util.UUID.randomUUID().toString().replace("-",""),id,22L);
                var request=new SeckillRequestEntity(); request.setRequestId(message.requestId());
                request.setActivityId(id); request.setUserId(22L); request.setStatus(SeckillRequestStatus.PROCESSING);
                request.setReservationTracked(true); request.setReservationConfirmed(false);
                requests.saveAndFlush(request);
                assertEquals(SeckillRedisResult.SUCCESS,reservations.trySeckill(message.requestId(),id,22L));
                assertEquals(1,requests.confirmReservation(message.requestId(),SeckillRequestStatus.PROCESSING,LocalDateTime.now()));
                var gate=new java.util.concurrent.CountDownLatch(1);
                var consume=executor.submit(() -> { gate.await(); return consumer.createOrder(message); });
                var compensate=executor.submit(() -> { gate.await(); failures.markFailedAndRollback(message,"unknown send outcome"); return true; });
                gate.countDown();
                consume.get(15,java.util.concurrent.TimeUnit.SECONDS);
                compensate.get(15,java.util.concurrent.TimeUnit.SECONDS);
                var saved=requests.findByRequestId(message.requestId()).orElseThrow();
                if(saved.getStatus()==SeckillRequestStatus.SUCCESS) {
                    assertNotNull(saved.getOrderId()); assertEquals(19,stock.getAvailableStock(id));
                    expireAndProcess(saved.getOrderId());
                } else {
                    assertEquals(SeckillRequestStatus.FAILED,saved.getStatus()); assertNull(saved.getOrderId());
                    assertTrue(orders.findAll().stream().noneMatch(o->o.getActivityId().equals(id)));
                    assertTrue(redis.hasKey("seckill:request-rollback:"+message.requestId()));
                }
                failures.markFailedAndRollback(message,"replay");
                failures.markDuplicateAndRollback(message);
                consumer.createOrder(message);
                assertEquals(20,stock.getAvailableStock(id));
                assertEquals(0L,redis.opsForSet().size(stock.getPurchasedUsersKey(id)));
            }
        } finally { executor.shutdownNow(); }
    }

    @Test
    void confirmedReservationWithMissingMarkerIsPersistedForReview() {
        var activity = new ActivityEntity();
        activity.setMerchantId(1L);
        activity.setAlbumId(1L);
        activity.setName("missing reservation marker");
        activity.setPrice(BigDecimal.ONE);
        activity.setTotalStock(1);
        activity.setAvailableStock(1);
        activity.setPurchaseLimit(1);
        activity.setPaymentTimeoutMinutes(15);
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(LocalDateTime.now().minusHours(1));
        activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
        Long activityId = activities.saveAndFlush(activity).getId();
        stock.initializeStock(activityId, 1);

        var message = new SeckillMessage(java.util.UUID.randomUUID().toString(), activityId, 22L);
        var request = new SeckillRequestEntity();
        request.setRequestId(message.requestId());
        request.setActivityId(activityId);
        request.setUserId(message.userId());
        request.setStatus(SeckillRequestStatus.PROCESSING);
        request.setReservationTracked(true);
        request.setReservationConfirmed(false);
        requests.saveAndFlush(request);

        var reservations = new SeckillRedisService(new SeckillRedisKeys(false), redis, stock);
        assertEquals(SeckillRedisResult.SUCCESS,
                reservations.trySeckill(message.requestId(), activityId, message.userId()));
        assertEquals(1, requests.confirmReservation(message.requestId(),
                SeckillRequestStatus.PROCESSING, LocalDateTime.now()));
        assertTrue(redis.delete("seckill:reservation:" + message.requestId()));

        assertThrows(ReconciliationRequiredException.class,
                () -> failures.markFailedAndRollback(message, "order delivery failed"));
        var saved = requests.findByRequestId(message.requestId()).orElseThrow();
        assertEquals(SeckillRequestStatus.COMPENSATING, saved.getStatus());
        assertTrue(saved.getReviewRequired());
        assertTrue(saved.getRecoveryError().contains("预扣标记缺失"));
        assertEquals(0, stock.getAvailableStock(activityId));
        assertTrue(redis.opsForSet().isMember(stock.getPurchasedUsersKey(activityId), "22"));
        assertFalse(redis.hasKey("seckill:request-rollback:" + message.requestId()));
    }

    void expireAndProcess(Long id) {
        var order=orders.findById(id).orElseThrow(); order.setPaymentDeadline(LocalDateTime.now().minusSeconds(1));
        orders.saveAndFlush(order);
        assertTrue(timeout.closeIfExpired(id));
        var task=tasks.findAll().stream().filter(t->t.getSourceOrderId().equals(id)).findFirst().orElseThrow();
        planner.plan(task.getId());
        worker.process(task.getId()); worker.process(task.getId());
        assertTrue(tasks.findById(task.getId()).orElseThrow().isCompleted());
    }

    @ParameterizedTest(name="crash after reservation = {0}")
    @ValueSource(booleans={false,true})
    void persistedRequestRecoversOnCleanupAcrossBothCrashWindows(boolean reserved) {
        var activity=new ActivityEntity();
        activity.setMerchantId(1L); activity.setAlbumId(1L); activity.setName("crash window");
        activity.setPrice(BigDecimal.ONE); activity.setTotalStock(20); activity.setAvailableStock(20);
        activity.setPurchaseLimit(1); activity.setPaymentTimeoutMinutes(15); activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(LocalDateTime.now().minusHours(1)); activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
        Long id=activities.saveAndFlush(activity).getId(); stock.initializeStock(id,20);
        var request=new SeckillRequestEntity();
        request.setRequestId(java.util.UUID.randomUUID().toString().replace("-",""));
        request.setActivityId(id); request.setUserId(22L); request.setStatus(SeckillRequestStatus.PROCESSING);
        request.setReservationTracked(true); request.setReservationConfirmed(false);
        requests.saveAndFlush(request);
        var reservations=new SeckillRedisService(new SeckillRedisKeys(false), redis,stock);
        if(reserved) reservations.trySeckill(request.getRequestId(),id,22L);
        // Simulate a restarted worker: no in-memory submission state is used.
        failures.processExpiredRequest(request.getRequestId(),LocalDateTime.now().plusSeconds(1));
        failures.processExpiredRequest(request.getRequestId(),LocalDateTime.now().plusSeconds(1));
        assertEquals(SeckillRequestStatus.FAILED,requests.findByRequestId(request.getRequestId()).orElseThrow().getStatus());
        assertEquals(20,stock.getAvailableStock(id));
        assertEquals(0L,redis.opsForSet().size(stock.getPurchasedUsersKey(id)));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->reservations.trySeckill(request.getRequestId(),id,22L));
        assertEquals(0,requests.confirmReservation(request.getRequestId(),SeckillRequestStatus.PROCESSING,LocalDateTime.now()));
    }

}
