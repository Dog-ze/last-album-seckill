package com.album.last.order.service;

import com.album.last.activity.*;
import com.album.last.order.OrderRepository;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.*;
import com.album.last.order.seckill.message.SeckillMessage;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.DefaultTransactionStatus;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real Spring proxies and JPA transactions against a private H2 database; no application startup. */
class RequestCompensationTransactionTest {
    AnnotationConfigApplicationContext context;
    RequestCompensationService service;
    SeckillRequestRepository requests;
    SeckillRedisService redis;
    FailingCommitManager transactions;
    SeckillMessage message = new SeckillMessage("transaction-r1", 10L, 1L);

    @BeforeEach void setup() {
        context = new AnnotationConfigApplicationContext(Config.class);
        service = context.getBean(RequestCompensationService.class);
        requests = context.getBean(SeckillRequestRepository.class);
        redis = context.getBean(SeckillRedisService.class);
        transactions = context.getBean(FailingCommitManager.class);
        var r = new SeckillRequestEntity(); r.setRequestId(message.requestId()); r.setActivityId(10L);
        r.setUserId(1L); r.setStatus(SeckillRequestStatus.PROCESSING); requests.saveAndFlush(r);
    }
    @AfterEach void close() { if (context != null) context.close(); }

    @Test void failedFirstCommitLeavesProcessingAndNeverTouchesRedis() {
        transactions.failNext = true;
        assertThrows(TransactionSystemException.class, () -> service.begin(message.requestId(), message, "failed", null, false));
        assertEquals(SeckillRequestStatus.PROCESSING, requests.findByRequestId(message.requestId()).orElseThrow().getStatus());
        verifyNoInteractions(redis);
    }

    @Test void redisSuccessAndFailedDatabaseCommitCanResumeWithoutDoubleRefund() {
        AtomicBoolean done = new AtomicBoolean();
        when(redis.isRequestRollbackDone(message.requestId(), 10L, 1L, false)).thenAnswer(i -> done.get());
        doAnswer(i -> { done.set(true); return null; }).when(redis).rollbackRequest(message.requestId(), 10L, 1L);
        service.begin(message.requestId(), message, "failed", null, false);
        transactions.failNext = true;
        assertThrows(TransactionSystemException.class, () -> service.complete(message));
        assertTrue(done.get());
        assertEquals(SeckillRequestStatus.COMPENSATING, requests.findByRequestId(message.requestId()).orElseThrow().getStatus());
        service.complete(message);
        verify(redis, times(1)).rollbackRequest(message.requestId(), 10L, 1L);
        assertEquals(SeckillRequestStatus.FAILED, requests.findByRequestId(message.requestId()).orElseThrow().getStatus());
    }

    @Test void realRepositoryCursorFiltersStatesAndBounds() {
        var rows = requests.findCleanupBatch(List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING),
                java.time.LocalDateTime.now().plusSeconds(1), 0, requests.findScanUpperBound(),
                org.springframework.data.domain.PageRequest.of(0, 10));
        assertEquals(1, rows.size());
        assertTrue(requests.findCleanupBatch(List.of(SeckillRequestStatus.FAILED),
                java.time.LocalDateTime.now().plusSeconds(1),0,requests.findScanUpperBound(),
                org.springframework.data.domain.PageRequest.of(0,10)).isEmpty());
    }


    @Test void sendThrowsAfterConsumerCommittedSuccessDoesNotRefund() throws Exception {
        var rabbit = mock(org.springframework.amqp.rabbit.core.RabbitTemplate.class);
        var user = mock(com.album.last.auth.LoginUser.class); when(user.getId()).thenReturn(1L);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        
        var sent = new java.util.concurrent.atomic.AtomicReference<String>();
        doAnswer(invocation -> {
            var m = mapper.readValue(invocation.getArgument(2,String.class), SeckillMessage.class);
            sent.set(m.requestId());
            var r = requests.findByRequestId(m.requestId()).orElseThrow();
            r.setStatus(SeckillRequestStatus.SUCCESS); r.setOrderId(99L);
            requests.saveAndFlush(r); // Simulate a separately committed consumer result before send returns.
            throw new IllegalStateException("send confirmation lost");
        }).when(rabbit).convertAndSend(anyString(),anyString(),anyString());
        var failures = new SeckillFailureService(service, mock(DuplicateOrderCompensationService.class), mock(RequestRecoveryService.class));
        var gate = mock(DurableReservationService.class);
        when(gate.trySeckill(anyString(),eq(10L),eq(1L))).thenReturn(SeckillRedisResult.SUCCESS);
        var submit = new SeckillService(mock(SeckillEligibilityService.class),gate,requests,rabbit,mapper,failures);
        assertThrows(IllegalStateException.class, () -> submit.seckill(user,10L));
        assertEquals(SeckillRequestStatus.SUCCESS,requests.findByRequestId(sent.get()).orElseThrow().getStatus());
        verify(redis,never()).rollbackRequest(any(),any(),any());
    }

    static class FailingCommitManager extends JpaTransactionManager {
        boolean failNext;
        FailingCommitManager(EntityManagerFactory factory) { super(factory); setRollbackOnCommitFailure(true); }
        @Override protected void doCommit(DefaultTransactionStatus status) {
            if (failNext) { failNext = false; throw new TransactionSystemException("Injected transaction commit failure"); }
            super.doCommit(status);
        }
    }
    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = SeckillRequestRepository.class)
    static class Config {
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory() {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
            factory.setPackagesToScan("com.album.last.order.seckill");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
            return factory;
        }
        @Bean FailingCommitManager transactionManager(EntityManagerFactory factory) { return new FailingCommitManager(factory); }
        @Bean SeckillRedisService redis() { return mock(SeckillRedisService.class); }
        @Bean ActivityRepository activities() {
            var repo = mock(ActivityRepository.class);
            when(repo.findByIdForUpdate(10L)).thenReturn(Optional.of(new ActivityEntity())); return repo;
        }
        @Bean OrderRepository orders() { return mock(OrderRepository.class); }
        @Bean OrderFollowupTaskRepository tasks() { return mock(OrderFollowupTaskRepository.class); }
        @Bean RequestCompensationService compensation(SeckillRequestRepository r, ActivityRepository a,
                OrderRepository o, OrderFollowupTaskRepository t, SeckillRedisService redis) {
            return new RequestCompensationService(r,a,o,t,redis);
        }
    }
}
