package com.album.last.order.service;

import com.album.last.auth.LoginUser;
import com.album.last.order.seckill.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class SeckillServiceTest {
    private final SeckillEligibilityService eligibility = mock(SeckillEligibilityService.class);
    private final DurableReservationService redis = mock(DurableReservationService.class);
    private final SeckillRequestRepository requests = mock(SeckillRequestRepository.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final SeckillFailureService failures = mock(SeckillFailureService.class);
    private final LoginUser user = mock(LoginUser.class);
    private SeckillService service() {
        when(user.getId()).thenReturn(1L);
        when(requests.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        when(requests.confirmReservation(anyString(),eq(SeckillRequestStatus.PROCESSING),any())).thenReturn(1);
        return new SeckillService(eligibility,redis,requests,rabbit,new ObjectMapper(),failures);
    }
    @Test void springProxyDoesNotCreateAnEmptySynchronizationAroundTheOrchestrator() {
        var target = service();
        var manager = new org.springframework.jdbc.datasource.DataSourceTransactionManager(
                mock(javax.sql.DataSource.class));
        var advice = new org.springframework.transaction.interceptor.TransactionInterceptor();
        advice.setTransactionManager(manager);
        advice.setTransactionAttributeSource(
                new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource());
        var factory = new org.springframework.aop.framework.ProxyFactory(target);
        factory.addAdvice(advice);
        doAnswer(invocation -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive());
            return null;
        }).when(eligibility).check(user, 10L);
        when(redis.trySeckill(anyString(), eq(10L), eq(1L))).thenReturn(SeckillRedisResult.SOLD_OUT);
        var proxied = (SeckillService) factory.getProxy();
        assertEquals(SeckillRedisResult.SOLD_OUT, proxied.seckill(user, 10L).getResult());
        assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive());
    }
    @Test void anExistingTransactionIsRejectedBeforeAnyWork() {
        var target = service();
        org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,
                    () -> target.seckill(user, 10L));
            verifyNoInteractions(eligibility, requests, redis, rabbit, failures);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
    @Test void anExistingEmptySynchronizationIsAlsoRejectedBeforeAnyWork() {
        var target = service();
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,
                    () -> target.seckill(user, 10L));
            verifyNoInteractions(eligibility, requests, redis, rabbit, failures);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }
    @Test void requestCommitsBeforeRedisAndConfirmationPrecedesPublish() {
        var service = service();
        when(redis.trySeckill(anyString(),eq(10L),eq(1L))).thenReturn(SeckillRedisResult.SUCCESS);
        assertEquals(SeckillRedisResult.SUCCESS,service.seckill(user,10L).getResult());
        var ordered = inOrder(requests,redis,rabbit);
        ordered.verify(requests).saveAndFlush(argThat(r -> r.usesTrackedReservation() && !r.hasConfirmedReservation()));
        ordered.verify(redis).trySeckill(anyString(),eq(10L),eq(1L));
        ordered.verify(requests).confirmReservation(anyString(),eq(SeckillRequestStatus.PROCESSING),any());
        ordered.verify(rabbit).convertAndSend(anyString(),anyString(),anyString());
    }
    @Test void soldOutPrecheckSkipsAllRequestWritesAndPublish() {
        var service = service();
        when(redis.isDefinitelySoldOut(10L, 1L)).thenReturn(true);

        var response = service.seckill(user, 10L);

        assertEquals(SeckillRedisResult.SOLD_OUT, response.getResult());
        assertNull(response.getRequestId());
        var ordered = inOrder(eligibility, redis);
        ordered.verify(eligibility).check(user, 10L);
        ordered.verify(redis).isDefinitelySoldOut(10L, 1L);
        verifyNoMoreInteractions(redis);
        verifyNoInteractions(requests, rabbit, failures);
    }
    @Test void insufficientStockFencesThePersistedRequestWithoutSending() {
        var service=service();
        when(redis.trySeckill(anyString(),eq(10L),eq(1L))).thenReturn(SeckillRedisResult.SOLD_OUT);
        assertEquals(SeckillRedisResult.SOLD_OUT,service.seckill(user,10L).getResult());
        verify(requests).saveAndFlush(any());
        verify(requests).rejectUnreserved(anyString(),eq(SeckillRequestStatus.PROCESSING),eq(SeckillRequestStatus.FAILED),anyString(),any());
        verifyNoInteractions(rabbit,failures);
    }
    @Test void activityWriterConflictDoesNotQueueForStockCompensation() {
        var service=service();
        var busy=new ReservationNotAttemptedException("activity busy");
        when(redis.trySeckill(anyString(),eq(10L),eq(1L))).thenThrow(busy);
        assertSame(busy,assertThrows(ReservationNotAttemptedException.class,()->service.seckill(user,10L)));
        verify(requests).rejectUnreserved(anyString(),eq(SeckillRequestStatus.PROCESSING),eq(SeckillRequestStatus.FAILED),anyString(),any());
        verifyNoInteractions(failures,rabbit);
    }
    @Test void duplicateWithoutReservationDoesNotRunCompensation() {
        var service=service();
        when(redis.trySeckill(anyString(),eq(10L),eq(1L))).thenReturn(SeckillRedisResult.DUPLICATE);
        assertEquals(SeckillRedisResult.DUPLICATE,service.seckill(user,10L).getResult());
        verify(requests).rejectUnreserved(anyString(),eq(SeckillRequestStatus.PROCESSING),eq(SeckillRequestStatus.FAILED),anyString(),any());
        verifyNoInteractions(failures,rabbit);
    }
    @Test void unknownDatabaseCommitNeverAttemptsRedisReservation() {
        var service=service();
        when(requests.saveAndFlush(any())).thenThrow(new IllegalStateException("commit response lost"));
        assertThrows(IllegalStateException.class,()->service.seckill(user,10L));
        verify(redis, never()).trySeckill(anyString(), anyLong(), anyLong());
        verifyNoInteractions(rabbit, failures);
    }
    @Test void lostReservationResponseStillStartsFencedCompensation() {
        var service=service();
        var error=new IllegalStateException("Redis response lost");
        when(redis.trySeckill(anyString(),eq(10L),eq(1L))).thenThrow(error);
        assertSame(error,assertThrows(IllegalStateException.class,()->service.seckill(user,10L)));
        verify(failures).markFailedAndRollback(any(),anyString());
        verifyNoInteractions(rabbit);
    }
    @Test void cleanupWinsBeforeConfirmationAndPreventsPublish() {
        var service=service();
        when(redis.trySeckill(anyString(),eq(10L),eq(1L))).thenReturn(SeckillRedisResult.SUCCESS);
        when(requests.confirmReservation(anyString(),any(),any())).thenReturn(0);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.seckill(user,10L));
        verifyNoInteractions(rabbit);
        verify(failures).markFailedAndRollback(any(),anyString());
    }
    @Test void failedSendKeepsRequestAndUsesStateCheckedCompensation() {
        var service=service();
        when(redis.trySeckill(anyString(),eq(10L),eq(1L))).thenReturn(SeckillRedisResult.SUCCESS);
        var error=new IllegalStateException("send outcome unknown");
        doThrow(error).when(rabbit).convertAndSend(anyString(),anyString(),anyString());
        assertSame(error,assertThrows(IllegalStateException.class,()->service.seckill(user,10L)));
        verify(failures).markFailedAndRollback(any(),anyString());
        verify(requests,never()).deleteById(any());
    }
}
