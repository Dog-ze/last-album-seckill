package com.album.last.order.service;
import com.album.last.order.seckill.*;
import com.album.last.order.seckill.message.SeckillMessage;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class SeckillFailureServiceTest {
    final RequestCompensationService normal = mock(RequestCompensationService.class);
    final DuplicateOrderCompensationService duplicate = mock(DuplicateOrderCompensationService.class);
    final SeckillFailureService service = new SeckillFailureService(normal, duplicate, mock(RequestRecoveryService.class));
    final SeckillMessage message = new SeckillMessage("r1", 10L, 1L);
    @Test void commitsCancellationBeforeReturningStock() {
        when(normal.begin("r1", message, "failed", null, false)).thenReturn(
                new RequestCompensationService.Decision(message, SeckillCompensationType.NORMAL));
        service.markFailedAndRollback(message, "failed");
        var order = inOrder(normal);
        order.verify(normal).begin("r1", message, "failed", null, false);
        order.verify(normal).complete(message);
        verifyNoInteractions(duplicate);
    }
    @Test void commitFailureDoesNotCallRedisStage() {
        when(normal.begin("r1", message, "failed", null, false)).thenThrow(new IllegalStateException("commit"));
        assertThrows(IllegalStateException.class, () -> service.markFailedAndRollback(message, "failed"));
        verify(normal, never()).complete(any());
    }
    @Test void terminalDecisionDoesNothing() {
        service.markFailedAndRollback(message, "failed");
        verify(normal, never()).complete(any());
    }
    @Test void persistedDuplicateTypeAlwaysUsesDuplicatePath() {
        when(normal.begin("r1", message, null, null, true)).thenReturn(
                new RequestCompensationService.Decision(message, SeckillCompensationType.DUPLICATE));
        service.resumeCompensation(message);
        verify(duplicate).compensate(message);
        verify(normal, never()).complete(any());
    }
    @Test void duplicateRejectionCommitsFirst() {
        when(duplicate.reject(message)).thenReturn(true);
        service.markDuplicateAndRollback(message);
        var order = inOrder(duplicate); order.verify(duplicate).reject(message); order.verify(duplicate).compensate(message);
    }
    @Test void duplicateCommitFailureCannotCompensate() {
        when(duplicate.reject(message)).thenThrow(new IllegalStateException("commit"));
        assertThrows(IllegalStateException.class, () -> service.markDuplicateAndRollback(message));
        verify(duplicate, never()).compensate(any());
    }
}
