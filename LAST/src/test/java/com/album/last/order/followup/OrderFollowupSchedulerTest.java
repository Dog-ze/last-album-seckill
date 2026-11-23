package com.album.last.order.followup;

import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.service.OrderTimeoutService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderFollowupSchedulerTest {
    @Mock OrderFollowupTaskRepository tasks;
    @Mock OrderFollowupWorker worker;
    @Mock OrderRepository orders;
    @Mock OrderTimeoutService timeoutService;

    @Test
    void processesEveryReadyTaskEvenIfOneFails() {
        when(tasks.findReadyIds(any(LocalDateTime.class), eq(PageRequest.of(0, 50))))
                .thenReturn(List.of(1L, 2L));
        doThrow(new IllegalStateException("test failure")).when(worker).process(1L);

        new OrderFollowupScheduler(tasks, worker, orders, timeoutService, mock(FollowupRecoveryService.class)).processTasks();

        verify(worker).process(1L);
        verify(worker).process(2L);
        verifyNoInteractions(orders, timeoutService);
    }

    @Test
    void checksEveryExpiredOrderEvenIfOneFails() {
        when(orders.findExpiredBatch(eq(OrderStatus.PENDING_PAYMENT), any(LocalDateTime.class), anyLong(), anyLong(),
                eq(PageRequest.of(0, 100)))).thenReturn(List.of(11L, 12L));
        doThrow(new IllegalStateException("test failure")).when(timeoutService).closeIfExpired(11L);

        new OrderFollowupScheduler(tasks, worker, orders, timeoutService, mock(FollowupRecoveryService.class)).closeExpiredOrders();

        verify(timeoutService).closeIfExpired(11L);
        verify(timeoutService).closeIfExpired(12L);
        verifyNoInteractions(tasks, worker);
    }

    @Test
    void emptyScansDoNotInvokeProcessors() {
        when(tasks.findReadyIds(any(LocalDateTime.class), eq(PageRequest.of(0, 50))))
                .thenReturn(List.of());
        when(orders.findExpiredBatch(eq(OrderStatus.PENDING_PAYMENT), any(LocalDateTime.class), anyLong(), anyLong(),
                eq(PageRequest.of(0, 100)))).thenReturn(List.of());
        OrderFollowupScheduler scheduler = new OrderFollowupScheduler(tasks, worker, orders, timeoutService, mock(FollowupRecoveryService.class));

        scheduler.processTasks();
        scheduler.closeExpiredOrders();

        verifyNoInteractions(worker, timeoutService);
    }
    @Test void advancesPastAnEntireFailingBatch() {
        when(orders.findScanUpperBound()).thenReturn(101L);
        when(orders.findExpiredBatch(any(), any(), eq(0L), eq(101L), any()))
            .thenReturn(java.util.stream.LongStream.rangeClosed(1,100).boxed().toList());
        when(orders.findExpiredBatch(any(), any(), eq(100L), eq(101L), any()))
            .thenReturn(List.of(101L));
        doThrow(new IllegalStateException("unavailable")).when(timeoutService).closeIfExpired(anyLong());
        var scheduler = new OrderFollowupScheduler(tasks, worker, orders, timeoutService, mock(FollowupRecoveryService.class));
        scheduler.closeExpiredOrders();
        scheduler.closeExpiredOrders();
        verify(timeoutService).closeIfExpired(101L);
        verify(orders, times(1)).findScanUpperBound();
        scheduler.closeExpiredOrders();
        verify(orders, times(2)).findScanUpperBound();
    }
}