package com.album.last.order.service;

import com.album.last.activity.*;
import com.album.last.order.*;
import com.album.last.order.followup.*;
import com.album.last.waitlist.WaitlistEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

/** Real H2 transactions: planning failure must not roll back the prior closure. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:deferred_close;MODE=MySQL;DB_CLOSE_DELAY=-1")
class DeferredClosureIntegrationTest {
    @Autowired ActivityRepository activities;
    @Autowired OrderRepository orders;
    @Autowired OrderFollowupTaskRepository tasks;
    @Autowired OrderTimeoutService timeout;
    @Autowired DeferredClosePlanner planner;
    @Autowired FollowupRecoveryService recovery;
    @MockitoBean OrderFollowupRedis redis;

    @Test void corruptWaitlistCannotPreventClosingAndCannotReleaseStock() {
        var a = new ActivityEntity(); a.setMerchantId(1L); a.setAlbumId(1L); a.setName("deferred closure");
        a.setPrice(BigDecimal.ONE); a.setTotalStock(1); a.setAvailableStock(0); a.setPurchaseLimit(1);
        a.setPaymentTimeoutMinutes(15); a.setStatus(ActivityStatus.PUBLISHED);
        a.setSaleStartTime(LocalDateTime.now().minusHours(1)); a.setSaleEndTime(LocalDateTime.now().plusHours(1));
        a = activities.saveAndFlush(a);
        var order = new OrderEntity(); order.setOrderNo("deferred-" + System.nanoTime());
        order.setActivityId(a.getId()); order.setAlbumId(1L); order.setMerchantId(1L); order.setUserId(888L);
        order.setUnitPrice(BigDecimal.ONE); order.setTotalAmount(BigDecimal.ONE); order.setQuantity(1);
        order.setSource(OrderSource.WAITLIST); order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setPaymentDeadline(LocalDateTime.now().minusMinutes(1));
        order = orders.saveAndFlush(order);
        assertTrue(timeout.closeIfExpired(order.getId()));
        var task = tasks.findBySourceOrderId(order.getId()).orElseThrow();
        assertTrue(task.getPlanningPending());
        var failure = assertThrows(IllegalStateException.class, () -> planner.plan(task.getId()));
        recovery.failed(task.getId(), failure);
        assertEquals(OrderStatus.CLOSED, orders.findById(order.getId()).orElseThrow().getStatus());
        assertTrue(tasks.findById(task.getId()).orElseThrow().getPlanningPending());
        assertFalse(tasks.findById(task.getId()).orElseThrow().isRedisDone());
        assertFalse(timeout.closeIfExpired(order.getId()));
        org.mockito.Mockito.verifyNoInteractions(redis);
    }
}
