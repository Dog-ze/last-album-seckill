package com.album.last.order.service;

import com.album.last.activity.service.ActivityStockService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** 使用独立临时 Redis 进程，不连接业务 Redis，不读写其持久化文件。 */
@EnabledIfSystemProperty(named = "last.test.redisExecutable", matches = ".+")
class DuplicateRollbackRedisTest {
    private static Process process;
    private static LettuceConnectionFactory connections;
    private static StringRedisTemplate redis;
    private static SeckillRedisService service;

    @BeforeAll
    static void startIsolatedRedis() throws Exception {
        Path dir = Files.createTempDirectory(Path.of("target"), "duplicate-redis-").toAbsolutePath();
        int port;
        try (ServerSocket freePort = new ServerSocket(0)) { port = freePort.getLocalPort(); }
        Path config = dir.resolve("redis.conf");
        Files.writeString(config, "bind 127.0.0.1\nport " + port + "\nsave \"\"\nappendonly no\ndir \""
                + dir.toString().replace('\\', '/') + "\"\n");
        process = new ProcessBuilder(System.getProperty("last.test.redisExecutable"), config.toString())
                .directory(dir.toFile()).redirectErrorStream(true)
                .redirectOutput(dir.resolve("server.log").toFile()).start();
        connections = new LettuceConnectionFactory("127.0.0.1", port);
        connections.afterPropertiesSet(); connections.start();
        redis = new StringRedisTemplate(connections);
        boolean ready = false;
        for (int attempt = 0; attempt < 50 && process.isAlive(); attempt++) {
            try { redis.opsForValue().get("ready"); ready = true; break; }
            catch (RuntimeException exception) { Thread.sleep(100); }
        }
        if (!ready) {
            stopIsolatedRedis();
            fail("独立测试 Redis 未启动，参见 " + dir.resolve("server.log"));
        }
        service = new SeckillRedisService(redis, new ActivityStockService(redis));
    }

    @AfterAll
    static void stopIsolatedRedis() throws Exception {
        if (connections != null) connections.destroy();
        if (process != null) { process.destroy(); if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) process.destroyForcibly(); }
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
        service.rollbackTrackedRequest("tracked-820",820L,12L,false,false);
        assertThrows(ResponseStatusException.class,()->service.trySeckill("tracked-820",820L,12L));
        assertEquals("20",redis.opsForValue().get("seckill:activity:stock:820"));
        assertFalse(redis.opsForSet().isMember("seckill:activity:purchased-users:820","12"));
    }
    @Test void trackedReservedRequestReturnsStockOnceAndNeverReservesAfterCancellation() {
        redis.opsForValue().set("seckill:activity:stock:821","20");
        assertEquals(com.album.last.order.seckill.SeckillRedisResult.SUCCESS,service.trySeckill("tracked-821",821L,12L));
        assertEquals(com.album.last.order.seckill.SeckillRedisResult.SUCCESS,service.trySeckill("tracked-821",821L,12L));
        assertEquals("19",redis.opsForValue().get("seckill:activity:stock:821"));
        service.rollbackTrackedRequest("tracked-821",821L,12L,false,false);
        service.rollbackTrackedRequest("tracked-821",821L,12L,false,false);
        assertThrows(ResponseStatusException.class,()->service.trySeckill("tracked-821",821L,12L));
        assertEquals("20",redis.opsForValue().get("seckill:activity:stock:821"));
    }
    @Test void trackedDuplicateWithoutReservationNeverRefundsAnotherUsersUnit() {
        redis.opsForValue().set("seckill:activity:stock:822","19");
        redis.opsForSet().add("seckill:activity:purchased-users:822","12");
        assertEquals(com.album.last.order.seckill.SeckillRedisResult.DUPLICATE,service.trySeckill("tracked-822",822L,12L));
        service.rollbackTrackedRequest("tracked-822",822L,12L,true,true);
        assertEquals("19",redis.opsForValue().get("seckill:activity:stock:822"));
        assertTrue(redis.opsForSet().isMember("seckill:activity:purchased-users:822","12"));
    }
    @Test void trackedCompensationCannotSwitchTypesOrAcceptCorruptedOwnership() {
        redis.opsForValue().set("seckill:activity:stock:823","20");
        service.rollbackTrackedRequest("tracked-823",823L,12L,false,false);
        assertThrows(ReconciliationRequiredException.class,()->service.rollbackTrackedRequest("tracked-823",823L,12L,true,false));
        redis.opsForValue().set("seckill:reservation:tracked-824","RESERVED:824:999");
        assertThrows(ReconciliationRequiredException.class,()->service.rollbackTrackedRequest("tracked-824",824L,12L,false,false));
    }
    @Test void trackedInvalidStockNeverRemovesQualification() {
        redis.opsForValue().set("seckill:activity:stock:825","20");
        service.trySeckill("tracked-825",825L,12L);
        redis.opsForValue().set("seckill:activity:stock:825","1.5");
        assertThrows(ReconciliationRequiredException.class,()->service.rollbackTrackedRequest("tracked-825",825L,12L,false,false));
        assertTrue(redis.opsForSet().isMember("seckill:activity:purchased-users:825","12"));
        assertFalse(redis.hasKey("seckill:request-rollback:tracked-825"));
    }
    @Test void followupRejectsInvalidStockBeforeRemovingQualification() {
        var followup = new com.album.last.order.followup.OrderFollowupRedis(redis,new ActivityStockService(redis));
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
