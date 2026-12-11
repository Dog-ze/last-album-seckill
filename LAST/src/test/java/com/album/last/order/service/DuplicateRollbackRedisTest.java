package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.service.ActivityStockService;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import static org.junit.jupiter.api.Assertions.*;

/** 使用独立临时 Redis 进程，不连接业务 Redis，不读写其持久化文件。 */
class DuplicateRollbackRedisTest {
    private static TestRedisServer server;
    private static LettuceConnectionFactory connections;
    private static StringRedisTemplate redis;
    private static SeckillRedisService service;

    @BeforeAll
    static void startIsolatedRedis() throws Exception {
        server = TestRedisServer.start();
        var config = new RedisStandaloneConfiguration("127.0.0.1", server.port);
        config.setPassword(server.password);
        connections = new LettuceConnectionFactory(config);
        connections.afterPropertiesSet();
        redis = new StringRedisTemplate(connections);
        service = new SeckillRedisService(new SeckillRedisKeys(false), redis, new ActivityStockService(new SeckillRedisKeys(false), redis));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void publicationFailureLeavesEitherOldOrFullyInitializedState(boolean clusterKeys) {
        var keys = new SeckillRedisKeys(clusterKeys);
        long activityId = 9701L;
        String stock = keys.stock(activityId);
        String users = keys.purchasedUsers(activityId);
        for (boolean sent : new boolean[]{false, true}) {
            redis.opsForValue().set(stock, "7");
            redis.opsForSet().add(users, "31");
            var interrupted = new StringRedisTemplate(connections) {
                @Override
                public <T> T execute(org.springframework.data.redis.core.script.RedisScript<T> script,
                                     java.util.List<String> scriptKeys, Object... args) {
                    if (sent) {
                        super.execute(script, scriptKeys, args);
                    }
                    throw new org.springframework.dao.DataAccessResourceFailureException("Simulated disconnect");
                }
            };
            assertThrows(org.springframework.dao.DataAccessResourceFailureException.class,
                    () -> new ActivityStockService(keys, interrupted).initializeStock(activityId, 2));
            assertEquals(sent ? "2" : "7", redis.opsForValue().get(stock));
            assertEquals(!sent, redis.opsForSet().isMember(users, "31"));

            var inventory = new ActivityStockService(keys, redis);
            inventory.initializeStock(activityId, 2);
            assertEquals("2", redis.opsForValue().get(stock));
            assertFalse(redis.hasKey(users));
        }
    }

    @AfterAll
    static void stopIsolatedRedis() throws Exception {
        try {
            if (connections != null) connections.destroy();
        } finally {
            if (server != null) server.close();
        }
    }

    @Test
    void extraStockIsReturnedOnceAndOriginalQualificationIsPreserved() {
        redis.opsForValue().set("seckill:activity:stock:801", "2");
        redis.opsForSet().add("seckill:activity:purchased-users:801", "12");
        service.rollbackDuplicateRequest("duplicate-801", 801L, 12L, true);
        service.rollbackDuplicateRequest("duplicate-801", 801L, 12L, true);
        assertEquals("3", redis.opsForValue().get("seckill:activity:stock:801"));
        assertEquals(Boolean.TRUE, redis.opsForSet().isMember("seckill:activity:purchased-users:801", "12"));
    }

    @Test
    void terminalOriginalOrderAllowsQualificationToBeReleasedOnlyOnce() {
        redis.opsForValue().set("seckill:activity:stock:802", "0");
        redis.opsForSet().add("seckill:activity:purchased-users:802", "12");
        service.rollbackDuplicateRequest("duplicate-802", 802L, 12L, false);
        service.rollbackDuplicateRequest("duplicate-802", 802L, 12L, false);
        assertEquals("1", redis.opsForValue().get("seckill:activity:stock:802"));
        assertEquals(Boolean.FALSE, redis.opsForSet().isMember("seckill:activity:purchased-users:802", "12"));
    }

    @Test
    void completedFollowupMayAlreadyHaveRemovedOriginalQualification() {
        redis.opsForValue().set("seckill:activity:stock:805", "3");
        service.rollbackDuplicateRequest("duplicate-805", 805L, 12L, false);
        service.rollbackDuplicateRequest("duplicate-805", 805L, 12L, false);
        assertEquals("4", redis.opsForValue().get("seckill:activity:stock:805"));
        assertEquals(Boolean.FALSE, redis.opsForSet().isMember("seckill:activity:purchased-users:805", "12"));
    }

    @Test
    void missingStockOrQualificationNeverCreatesStock() {
        assertThrows(ReconciliationRequiredException.class,
                () -> service.rollbackDuplicateRequest("duplicate-803", 803L, 12L, true));
        assertNull(redis.opsForValue().get("seckill:activity:stock:803"));
        redis.opsForValue().set("seckill:activity:stock:804", "0");
        assertThrows(ReconciliationRequiredException.class,
                () -> service.rollbackDuplicateRequest("duplicate-804", 804L, 12L, true));
        assertEquals("0", redis.opsForValue().get("seckill:activity:stock:804"));
        assertNull(redis.opsForValue().get("seckill:duplicate-rollback:duplicate-804"));
    }

    @Test void normalRefundIsIdempotentEvenAfterUserBuysAgain() {
        redis.opsForValue().set("seckill:activity:stock:810", "0");
        redis.opsForSet().add("seckill:activity:purchased-users:810", "12");
        service.rollbackRequest("normal-810",810L,12L);
        service.rollbackRequest("normal-810",810L,12L);
        assertEquals("1",redis.opsForValue().get("seckill:activity:stock:810"));
        service.trySeckill("repurchase-810",810L,12L);
        service.rollbackRequest("normal-810",810L,12L);
        assertEquals("0",redis.opsForValue().get("seckill:activity:stock:810"));
        assertTrue(redis.opsForSet().isMember("seckill:activity:purchased-users:810","12"));
    }
    @Test void invalidStockNeverRemovesQualificationOrWritesMarker() {
        int i=0;
        for (String stock : new String[]{"1.5","-1","abc","2147483647","01","99999999999999999999"}) {
            String id="bad-stock-"+(i++);
            redis.opsForValue().set("seckill:activity:stock:811",stock);
            redis.opsForSet().add("seckill:activity:purchased-users:811","12");
            assertThrows(ReconciliationRequiredException.class, () -> service.rollbackRequest(id,811L,12L));
            assertEquals(stock,redis.opsForValue().get("seckill:activity:stock:811"));
            assertTrue(redis.opsForSet().isMember("seckill:activity:purchased-users:811","12"));
            assertFalse(redis.hasKey("seckill:request-rollback:"+id));
        }
    }
    @Test void crossTypeRefundAndMismatchedIdentityAreRejected() {
        redis.opsForValue().set("seckill:activity:stock:812","0");
        redis.opsForSet().add("seckill:activity:purchased-users:812","12");
        service.rollbackRequest("cross-812",812L,12L);
        assertThrows(ReconciliationRequiredException.class, () -> service.rollbackDuplicateRequest("cross-812",812L,12L,false));
        assertThrows(ReconciliationRequiredException.class, () -> service.rollbackRequest("cross-812",812L,13L));
        assertEquals("1",redis.opsForValue().get("seckill:activity:stock:812"));
    }
    @Test void legacyDuplicateMarkerCanFinishWithoutStockAndQualification() {
        redis.opsForValue().set("seckill:duplicate-rollback:legacy-813","1");
        assertTrue(service.isRequestRollbackDone("legacy-813",813L,12L,true));
        service.rollbackDuplicateRequest("legacy-813",813L,12L,true);
        assertFalse(redis.hasKey("seckill:activity:stock:813"));
    }
    @Test void wrongRedisTypesAndMissingNormalMembershipCannotSucceed() {
        redis.opsForValue().set("seckill:activity:stock:814","0");
        assertThrows(ReconciliationRequiredException.class, () -> service.rollbackRequest("normal-814",814L,12L));
        redis.opsForValue().set("seckill:activity:purchased-users:814","bad-type");
        assertThrows(ReconciliationRequiredException.class, () -> service.rollbackRequest("normal-814",814L,12L));
        assertEquals("0",redis.opsForValue().get("seckill:activity:stock:814"));
        assertFalse(redis.hasKey("seckill:request-rollback:normal-814"));
    }

    @Test void concurrentRefundsReturnExactlyOneItem() throws Exception {
        redis.opsForValue().set("seckill:activity:stock:815","0");
        redis.opsForSet().add("seckill:activity:purchased-users:815","12");
        var executor=java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var jobs=new java.util.ArrayList<java.util.concurrent.Callable<Void>>();
            for(int i=0;i<12;i++) jobs.add(() -> { service.rollbackRequest("concurrent-815",815L,12L); return null; });
            for(var result:executor.invokeAll(jobs)) result.get();
            assertEquals("1",redis.opsForValue().get("seckill:activity:stock:815"));
        } finally { executor.shutdownNow(); }
    }

    @Test void trackedCancellationBeforeReserveFencesLateReservation() {
        redis.opsForValue().set("seckill:activity:stock:820", "20");
        service.rollbackTrackedRequest("tracked-820",820L,12L,false,false,false);
        assertThrows(ResponseStatusException.class,()->service.trySeckill("tracked-820",820L,12L));
        assertEquals("20",redis.opsForValue().get("seckill:activity:stock:820"));
        assertFalse(redis.opsForSet().isMember("seckill:activity:purchased-users:820","12"));
    }
    @Test void trackedReservedRequestReturnsStockOnceAndNeverReservesAfterCancellation() {
        redis.opsForValue().set("seckill:activity:stock:821","20");
        assertEquals(com.album.last.order.seckill.SeckillRedisResult.SUCCESS,service.trySeckill("tracked-821",821L,12L));
        assertEquals(com.album.last.order.seckill.SeckillRedisResult.SUCCESS,service.trySeckill("tracked-821",821L,12L));
        assertEquals("19",redis.opsForValue().get("seckill:activity:stock:821"));
        service.rollbackTrackedRequest("tracked-821",821L,12L,false,false,false);
        service.rollbackTrackedRequest("tracked-821",821L,12L,false,false,false);
        assertThrows(ResponseStatusException.class,()->service.trySeckill("tracked-821",821L,12L));
        assertEquals("20",redis.opsForValue().get("seckill:activity:stock:821"));
    }
    @Test void trackedDuplicateWithoutReservationNeverRefundsAnotherUsersUnit() {
        redis.opsForValue().set("seckill:activity:stock:822","19");
        redis.opsForSet().add("seckill:activity:purchased-users:822","12");
        assertEquals(com.album.last.order.seckill.SeckillRedisResult.DUPLICATE,service.trySeckill("tracked-822",822L,12L));
        service.rollbackTrackedRequest("tracked-822",822L,12L,true,true,false);
        assertEquals("19",redis.opsForValue().get("seckill:activity:stock:822"));
        assertTrue(redis.opsForSet().isMember("seckill:activity:purchased-users:822","12"));
    }
    @Test void trackedCompensationCannotSwitchTypesOrAcceptCorruptedOwnership() {
        redis.opsForValue().set("seckill:activity:stock:823","20");
        service.rollbackTrackedRequest("tracked-823",823L,12L,false,false,false);
        assertThrows(ReconciliationRequiredException.class,()->service.rollbackTrackedRequest("tracked-823",823L,12L,true,false,false));
        redis.opsForValue().set("seckill:reservation:tracked-824","RESERVED:824:999");
        assertThrows(ReconciliationRequiredException.class,()->service.rollbackTrackedRequest("tracked-824",824L,12L,false,false,false));
    }
    @Test void missingConfirmedMarkerLeavesRequestForReview() {
        String stock = "seckill:activity:stock:826";
        redis.opsForValue().set(stock, "1");
        assertEquals(com.album.last.order.seckill.SeckillRedisResult.SUCCESS,
                service.trySeckill("tracked-826", 826L, 12L));
        redis.delete("seckill:reservation:tracked-826");
        assertThrows(ReconciliationRequiredException.class,
                () -> service.rollbackTrackedRequest("tracked-826", 826L, 12L, false, false, true));
        assertEquals("0", redis.opsForValue().get(stock));
        assertTrue(redis.opsForSet().isMember("seckill:activity:purchased-users:826", "12"));
        assertFalse(redis.hasKey("seckill:request-rollback:tracked-826"));
    }
    @Test void trackedInvalidStockNeverRemovesQualification() {
        redis.opsForValue().set("seckill:activity:stock:825","20");
        service.trySeckill("tracked-825",825L,12L);
        redis.opsForValue().set("seckill:activity:stock:825","1.5");
        assertThrows(ReconciliationRequiredException.class,()->service.rollbackTrackedRequest("tracked-825",825L,12L,false,false,false));
        assertTrue(redis.opsForSet().isMember("seckill:activity:purchased-users:825","12"));
        assertFalse(redis.hasKey("seckill:request-rollback:tracked-825"));
    }
    @Test void followupRejectsInvalidStockBeforeRemovingQualification() {
        var followup = new com.album.last.order.followup.OrderFollowupRedis(new SeckillRedisKeys(false), redis,new ActivityStockService(new SeckillRedisKeys(false), redis));
        var task = new com.album.last.order.followup.OrderFollowupTask();
        task.setActivityId(826L); task.setSourceOrderId(826L); task.setFromUserId(12L);
        for(String invalid : new String[]{"1.5","-1","01","2147483647","9223372036854775807"}) {
            redis.opsForValue().set("seckill:activity:stock:826",invalid);
            redis.opsForSet().add("seckill:activity:purchased-users:826","12");
            assertThrows(IllegalStateException.class,()->followup.execute(task));
            assertEquals(invalid,redis.opsForValue().get("seckill:activity:stock:826"));
            assertTrue(redis.opsForSet().isMember("seckill:activity:purchased-users:826","12"));
            assertFalse(redis.hasKey("seckill:followup:done:826"));
        }
        redis.opsForValue().set("seckill:activity:stock:826","19");
        followup.execute(task); followup.execute(task);
        assertEquals("20",redis.opsForValue().get("seckill:activity:stock:826"));
        assertFalse(redis.opsForSet().isMember("seckill:activity:purchased-users:826","12"));
    }

}
