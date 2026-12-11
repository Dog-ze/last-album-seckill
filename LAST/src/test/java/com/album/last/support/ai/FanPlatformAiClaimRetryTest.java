package com.album.last.support.ai;

import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.mockito.Mockito.*;

class FanPlatformAiClaimRetryTest {
    @Test
    void lostClaimPicksUpAnotherConversationInSamePoll() {
        var tasks = mock(FanPlatformAiTaskStore.class);
        var answers = mock(FanPlatformAnswerService.class);
        var a = new FanPlatformAiTaskStore.Candidate(1, 10);
        var b = new FanPlatformAiTaskStore.Candidate(2, 20);
        var won = new FanPlatformAiTaskStore.Attempt(b, 1, "Hello");
        var answer = FanPlatformAnswerService.Answer.reply("Hi");
        when(tasks.next()).thenReturn(Optional.of(a)).thenReturn(Optional.of(b));
        when(tasks.claim(a, 80)).thenReturn(Optional.empty());
        when(tasks.claim(b, 80)).thenReturn(Optional.of(won));
        when(answers.answer(won)).thenReturn(answer);
        new FanPlatformAiReplyService(tasks, answers, 30).processNext();
        verify(tasks).complete(won, answer);
        verify(answers).answer(won);
        verifyNoMoreInteractions(answers);
    }

    @Test
    void repeatedCollisionsYieldAfterThreeTries() {
        var tasks = mock(FanPlatformAiTaskStore.class);
        var answers = mock(FanPlatformAnswerService.class);
        var a = new FanPlatformAiTaskStore.Candidate(1, 10);
        when(tasks.next()).thenReturn(Optional.of(a));
        new FanPlatformAiReplyService(tasks, answers, 30).processNext();
        verify(tasks, times(3)).claim(a, 80);
        verifyNoInteractions(answers);
    }
}
