package com.album.last.order.seckill;
import com.album.last.order.service.SeckillFailureService;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class SeckillRequestCleanupSchedulerTest {
    @Test void failingFirstBatchDoesNotStarveLaterRequestsAcrossTicks() {
        var requests = mock(SeckillRequestRepository.class);
        var failures = mock(SeckillFailureService.class);
        var scheduler = new SeckillRequestCleanupScheduler(requests, failures, 120, 1, 1, 30000);
        when(requests.findScanUpperBound()).thenReturn(3L);
        when(requests.findCleanupBatch(any(), any(), eq(0L), eq(3L), any())).thenReturn(List.of(row(1L)));
        when(requests.findCleanupBatch(any(), any(), eq(1L), eq(3L), any())).thenReturn(List.of(row(2L)));
        when(requests.findCleanupBatch(any(), any(), eq(2L), eq(3L), any())).thenReturn(List.of(row(3L)));
        doThrow(new IllegalStateException("fail")).when(failures).processExpiredRequest(eq("r1"), any());
        scheduler.cleanup(); scheduler.cleanup(); scheduler.cleanup();
        verify(failures).processExpiredRequest(eq("r2"), any());
        verify(failures).processExpiredRequest(eq("r3"), any());
        verify(requests, times(1)).findScanUpperBound();
        scheduler.cleanup();
        verify(requests, times(2)).findScanUpperBound();
    }
    @Test void rejectsUnboundedConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new SeckillRequestCleanupScheduler(null,null,120,0,5,30000));
    }
    private SeckillRequestEntity row(long id) {
        var row = new SeckillRequestEntity(); row.setId(id); row.setRequestId("r"+id); return row;
    }
}
