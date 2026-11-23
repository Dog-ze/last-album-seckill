package com.album.last.activity.service;
import com.album.last.activity.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:activity_finish;MODE=MySQL;DB_CLOSE_DELAY=-1")
@Transactional
class ActivityFinishSchedulerTest {
    @Autowired ActivityRepository repository;
    @Autowired ActivityFinishScheduler scheduler;
    @Test void onlyExpiredPublishedRowsChangeAndReplayIsIdempotent() {
        var expired = save(ActivityStatus.PUBLISHED, LocalDateTime.now().minusMinutes(1));
        var future = save(ActivityStatus.PUBLISHED, LocalDateTime.now().plusMinutes(30));
        var cancelled = save(ActivityStatus.CANCELLED, LocalDateTime.now().minusMinutes(1));
        scheduler.finishExpiredActivities(); scheduler.finishExpiredActivities();
        assertEquals(ActivityStatus.FINISHED, repository.findById(expired.getId()).orElseThrow().getStatus());
        assertEquals(ActivityStatus.PUBLISHED, repository.findById(future.getId()).orElseThrow().getStatus());
        assertEquals(ActivityStatus.CANCELLED, repository.findById(cancelled.getId()).orElseThrow().getStatus());
        assertEquals(7, repository.findById(expired.getId()).orElseThrow().getTotalStock());
    }
    private ActivityEntity save(ActivityStatus status, LocalDateTime end) {
        var a = new ActivityEntity(); a.setMerchantId(1L); a.setAlbumId(1L); a.setName("finish test");
        a.setPrice(BigDecimal.ONE); a.setTotalStock(7); a.setAvailableStock(7); a.setPurchaseLimit(1);
        a.setPaymentTimeoutMinutes(15); a.setStatus(status); a.setSaleStartTime(LocalDateTime.now().minusHours(1)); a.setSaleEndTime(end);
        return repository.saveAndFlush(a);
    }
}
