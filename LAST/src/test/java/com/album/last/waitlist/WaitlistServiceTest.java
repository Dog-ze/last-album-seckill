package com.album.last.waitlist;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderRepository;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.OrderStatus;
import com.album.last.user.UserRole;
import com.album.last.waitlist.vo.WaitlistResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WaitlistServiceTest {

    @Mock
    private WaitlistEntryRepository waitlistEntryRepository;

    @Mock
    private ActivityRepository activityRepository;

    @Mock
    private ActivityStockService activityStockService;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderFollowupTaskRepository followupTasks;

    @Mock
    private com.album.last.order.seckill.SeckillRequestRepository seckillRequests;

    @InjectMocks
    private WaitlistService waitlistService;

    @Test
    void processingOrCompensatingRequestCannotJoinWaitlist() {
        when(activityRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(onSaleActivity()));
        when(seckillRequests.existsByActivityIdAndUserIdAndStatusIn(2L, 1L,
                List.of(com.album.last.order.seckill.SeckillRequestStatus.PROCESSING,
                        com.album.last.order.seckill.SeckillRequestStatus.COMPENSATING))).thenReturn(true);
        var error = assertThrows(ResponseStatusException.class,
                () -> waitlistService.join(fanUser(1L), 2L));
        assertEquals("抢购请求正在处理，请稍后再试", error.getReason());
        verify(waitlistEntryRepository, never()).save(any());
    }

    @Test
    void soldOutActivityAllowsFanToJoinWaitlist() {
        when(activityRepository.findByIdForUpdate(2L))
                .thenReturn(Optional.of(onSaleActivity()));
        when(activityStockService.getAvailableStock(2L)).thenReturn(0);
        when(orderRepository.existsByActivityIdAndUserIdAndStatusIn(
                2L, 1L, List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID)
        ))
                .thenReturn(false);
        when(waitlistEntryRepository.existsByActivityIdAndUserIdAndStatusIn(
                2L, 1L, List.of(WaitlistStatus.WAITING, WaitlistStatus.OFFERED)
        ))
                .thenReturn(false);
        when(waitlistEntryRepository.save(any()))
                .thenAnswer(invocation -> {
                    WaitlistEntryEntity entry = invocation.getArgument(0);
                    entry.setId(10L);
                    entry.setJoinedAt(LocalDateTime.now());
                    return entry;
                });

        WaitlistResponse response = waitlistService.join(fanUser(1L), 2L);

        assertEquals(10L, response.getId());
        assertEquals(WaitlistStatus.WAITING, response.getStatus());

        ArgumentCaptor<WaitlistEntryEntity> captor =
                ArgumentCaptor.forClass(WaitlistEntryEntity.class);
        verify(waitlistEntryRepository).save(captor.capture());
        assertEquals(2L, captor.getValue().getActivityId());
        assertEquals(1L, captor.getValue().getUserId());
        assertEquals(WaitlistStatus.WAITING, captor.getValue().getStatus());
    }

    @Test
    void activityWithAvailableStockRejectsWaitlistJoin() {
        when(activityRepository.findByIdForUpdate(2L))
                .thenReturn(Optional.of(onSaleActivity()));
        when(activityStockService.getAvailableStock(2L)).thenReturn(1);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> waitlistService.join(fanUser(1L), 2L)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("当前仍有库存，请直接参与抢购", exception.getReason());
        verify(waitlistEntryRepository, never()).save(any());
    }

    @Test
    void cannotRejoinWhileUsersQualificationIsStillPending() {
        when(activityRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(onSaleActivity()));
        when(followupTasks.existsPendingQualification(2L, 1L)).thenReturn(true);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> waitlistService.join(fanUser(1L), 2L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("购买资格正在更新，请稍后再试", error.getReason());
        verify(waitlistEntryRepository, never()).save(any());
    }

    @Test
    void cannotJoinWhileStockReleaseIsStillPending() {
        when(activityRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(onSaleActivity()));
        when(followupTasks.existsByActivityIdAndTargetOrderIdIsNullAndRedisDoneFalse(2L)).thenReturn(true);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> waitlistService.join(fanUser(1L), 2L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(waitlistEntryRepository, never()).save(any());
        verify(activityStockService, never()).getAvailableStock(any());
    }

    @Test
    void duplicateWaitlistEntryIsRejected() {
        when(activityRepository.findByIdForUpdate(2L))
                .thenReturn(Optional.of(onSaleActivity()));
        when(activityStockService.getAvailableStock(2L)).thenReturn(0);
        when(waitlistEntryRepository.existsByActivityIdAndUserIdAndStatusIn(
                2L, 1L, List.of(WaitlistStatus.WAITING, WaitlistStatus.OFFERED)
        ))
                .thenReturn(true);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> waitlistService.join(fanUser(1L), 2L)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("你正在本场活动候补中，不能重复加入", exception.getReason());
        verify(waitlistEntryRepository, never()).save(any());
    }

    @Test
    void nonFanCannotJoinWaitlist() {
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> waitlistService.join(adminUser(), 2L)
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals("只有粉丝账号可以加入候补", exception.getReason());
        verify(activityRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void waitingFanCanLeaveWaitlist() {
        WaitlistEntryEntity entry = waitingEntry();
        when(waitlistEntryRepository.findFirstByActivityIdAndUserIdAndStatusOrderByJoinedAtDesc(
                2L, 1L, WaitlistStatus.WAITING))
                .thenReturn(Optional.of(entry));
        when(waitlistEntryRepository.save(entry)).thenReturn(entry);

        WaitlistResponse response = waitlistService.leave(fanUser(1L), 2L);

        assertEquals(WaitlistStatus.CANCELLED, response.getStatus());
        assertEquals(WaitlistStatus.CANCELLED, entry.getStatus());
        assertNotNull(entry.getCancelledAt());
        verify(waitlistEntryRepository).save(entry);
    }

    @Test
    void noWaitingEntryCannotBeExitedThroughWaitlistEndpoint() {
        // OFFERED 必须通过取消订单接口处理；查询 WAITING 时不会返回它。
        when(waitlistEntryRepository.findFirstByActivityIdAndUserIdAndStatusOrderByJoinedAtDesc(
                2L, 1L, WaitlistStatus.WAITING))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> waitlistService.leave(fanUser(1L), 2L)
        );

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals("未找到正在等待的候补记录", exception.getReason());
        verify(waitlistEntryRepository, never()).save(any());
    }

    @Test
    void repeatedExitDoesNotWriteAnotherCancellation() {
        WaitlistEntryEntity entry = waitingEntry();
        when(waitlistEntryRepository.findFirstByActivityIdAndUserIdAndStatusOrderByJoinedAtDesc(
                2L, 1L, WaitlistStatus.WAITING))
                .thenAnswer(invocation -> entry.getStatus() == WaitlistStatus.WAITING
                        ? Optional.of(entry) : Optional.empty());
        when(waitlistEntryRepository.save(entry)).thenReturn(entry);

        waitlistService.leave(fanUser(1L), 2L);
        LocalDateTime firstCancellationTime = entry.getCancelledAt();
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> waitlistService.leave(fanUser(1L), 2L));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        assertEquals(firstCancellationTime, entry.getCancelledAt());
        verify(waitlistEntryRepository, org.mockito.Mockito.times(1)).save(entry);
        org.mockito.Mockito.verifyNoInteractions(activityStockService, orderRepository);
    }

    @Test
    void anotherUserCannotExitOwnersWaitlist() {
        // 仓库按当前登录用户查询；用户 2 查不到用户 1 的候补记录。
        when(waitlistEntryRepository.findFirstByActivityIdAndUserIdAndStatusOrderByJoinedAtDesc(
                2L, 2L, WaitlistStatus.WAITING)).thenReturn(Optional.empty());
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> waitlistService.leave(fanUser(2L), 2L));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        verify(waitlistEntryRepository, never()).save(any());
        org.mockito.Mockito.verifyNoInteractions(activityStockService, orderRepository);
    }

    private LoginUser fanUser(Long userId) {
        return new LoginUser(userId, "fan" + userId, UserRole.FAN);
    }

    private LoginUser adminUser() {
        return new LoginUser(99L, "admin", UserRole.ADMIN);
    }

    private ActivityEntity onSaleActivity() {
        ActivityEntity activity = new ActivityEntity();
        activity.setId(2L);
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(LocalDateTime.now().minusMinutes(1));
        activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
        return activity;
    }

    private WaitlistEntryEntity waitingEntry() {
        WaitlistEntryEntity entry = new WaitlistEntryEntity();
        entry.setId(10L);
        entry.setActivityId(2L);
        entry.setUserId(1L);
        entry.setStatus(WaitlistStatus.WAITING);
        entry.setJoinedAt(LocalDateTime.now());
        return entry;
    }
}
