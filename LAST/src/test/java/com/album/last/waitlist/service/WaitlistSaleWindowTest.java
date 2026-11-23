package com.album.last.waitlist.service;

import com.album.last.activity.*;
import com.album.last.album.AlbumRepository;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.*;
import com.album.last.order.followup.OrderFollowupTaskRecorder;
import com.album.last.waitlist.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class WaitlistSaleWindowTest {
    static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 18, 10, 0);
    final WaitlistEntryRepository entries = mock(WaitlistEntryRepository.class);
    final OrderRepository orders = mock(OrderRepository.class);
    final OrderFollowupTaskRecorder tasks = mock(OrderFollowupTaskRecorder.class);
    final NotificationService notifications = mock(NotificationService.class);
    final ActivityRepository activities = mock(ActivityRepository.class);
    final WaitlistFulfillmentService service = new WaitlistFulfillmentService(
            entries, orders, tasks, notifications, mock(AlbumRepository.class), activities);
    ActivityEntity activity;
    OrderEntity source;
    MockedStatic<LocalDateTime> clock;

    @BeforeEach void setUp() {
        clock = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS);
        clock.when(LocalDateTime::now).thenReturn(NOW);
        activity = new ActivityEntity();
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(NOW.minusHours(1));
        activity.setSaleEndTime(NOW.plusHours(1));
        when(activities.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
        source = new OrderEntity();
        source.setId(77L); source.setActivityId(10L); source.setUserId(1001L);
        source.setSource(OrderSource.SECKILL); source.setAlbumId(5L); source.setMerchantId(3L);
        source.setQuantity(1); source.setUnitPrice(new BigDecimal("99.00"));
    }

    @AfterEach void tearDown() { clock.close(); }

    @Test void pastEndTimeOnlyReleasesStockEvenWhenStillPublished() {
        activity.setSaleEndTime(NOW.minusSeconds(1));
        assertOnlyReleasesStock();
    }

    @Test void exactEndTimeOnlyReleasesStock() {
        activity.setSaleEndTime(NOW);
        assertOnlyReleasesStock();
    }

    @Test void notStartedActivityDoesNotOfferAnOrder() {
        activity.setSaleStartTime(NOW.plusSeconds(1));
        assertOnlyReleasesStock();
    }

    @ParameterizedTest
    @EnumSource(value = ActivityStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "PUBLISHED")
    void nonPublishedActivityOnlyReleasesStock(ActivityStatus status) {
        activity.setStatus(status);
        assertOnlyReleasesStock();
    }

    @Test void missingScheduleDoesNotOfferAnOrder() {
        activity.setSaleStartTime(null);
        assertOnlyReleasesStock();
    }

    @Test void activityLockWaitCrossingEndUsesFreshTime() {
        activity.setSaleEndTime(NOW.plusSeconds(1));
        when(activities.findByIdForUpdate(10L)).thenAnswer(i -> {
            clock.when(LocalDateTime::now).thenReturn(NOW.plusSeconds(1));
            return Optional.of(activity);
        });
        assertOnlyReleasesStock();
    }

    @Test void waitingEntryLockWaitCrossingEndDoesNotOfferAnOrder() {
        activity.setSaleEndTime(NOW.plusSeconds(1));
        var next = nextEntry();
        when(entries.findFirstByActivityIdAndStatusOrderByJoinedAtAsc(10L, WaitlistStatus.WAITING))
                .thenAnswer(i -> {
                    clock.when(LocalDateTime::now).thenReturn(NOW.plusSeconds(1));
                    return Optional.of(next);
                });
        service.fulfillAfterOrderClosed(source, NOW);
        assertEquals(WaitlistStatus.WAITING, next.getStatus());
        verify(tasks).record(source, null);
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(notifications);
    }

    @Test void nearEndOfferKeepsFullFifteenMinuteDeadline() {
        activity.setSaleEndTime(NOW.plusMinutes(1));
        var next = nextEntry();
        when(entries.findFirstByActivityIdAndStatusOrderByJoinedAtAsc(10L, WaitlistStatus.WAITING))
                .thenReturn(Optional.of(next));
        when(orders.saveAndFlush(any())).thenAnswer(i -> {
            OrderEntity order = i.getArgument(0);
            order.setId(99L);
            assertEquals(NOW.plusMinutes(15), order.getPaymentDeadline());
            assertEquals(1, order.getQuantity());
            return order;
        });
        service.fulfillAfterOrderClosed(source, NOW);
        assertEquals(WaitlistStatus.OFFERED, next.getStatus());
        verify(orders).saveAndFlush(any());
        verify(notifications).createWaitlistOfferedNotice(2001L, "限量专辑", NOW.plusMinutes(15));
    }

    @Test void expiredOriginalWaitlistStillExpiresAndReleasesStockAfterEnd() {
        var original = originalEntry(WaitlistStatus.OFFERED);
        activity.setSaleEndTime(NOW);
        service.fulfillAfterOrderClosed(source, NOW);
        assertEquals(WaitlistStatus.EXPIRED, original.getStatus());
        assertEquals(NOW, original.getExpiredAt());
        verify(tasks).record(source, null);
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(notifications);
    }

    @Test void cancelledOriginalWaitlistStillCancelsAndReleasesAfterEnd() {
        var original = originalEntry(WaitlistStatus.OFFERED);
        activity.setSaleEndTime(NOW);
        service.fulfillAfterOrderCancelled(source, NOW);
        assertEquals(WaitlistStatus.CANCELLED, original.getStatus());
        assertEquals(NOW, original.getCancelledAt());
        verify(tasks).record(source, null);
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(notifications);
    }

    @Test void refundedOriginalWaitlistStillUpdatesAndReleasesAfterEnd() {
        var original = originalEntry(WaitlistStatus.FULFILLED);
        activity.setSaleEndTime(NOW);
        service.fulfillAfterOrderRefunded(source, NOW);
        assertEquals(WaitlistStatus.REFUNDED, original.getStatus());
        verify(tasks).record(source, null);
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(notifications);
    }

    void assertOnlyReleasesStock() {
        service.fulfillAfterOrderClosed(source, NOW);
        verify(tasks).record(source, null);
        verifyNoInteractions(entries, notifications);
        verify(orders, never()).saveAndFlush(any());
    }

    WaitlistEntryEntity nextEntry() {
        var entry = new WaitlistEntryEntity();
        entry.setUserId(2001L); entry.setStatus(WaitlistStatus.WAITING);
        return entry;
    }

    WaitlistEntryEntity originalEntry(WaitlistStatus status) {
        source.setSource(OrderSource.WAITLIST);
        var entry = new WaitlistEntryEntity(); entry.setStatus(status);
        when(entries.findByOrderId(77L)).thenReturn(Optional.of(entry));
        return entry;
    }
}
