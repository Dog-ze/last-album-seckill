package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SeckillEligibilityServiceTest {

    @Mock
    private ActivityRepository activityRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private SeckillRequestRepository seckillRequestRepository;

    @Mock
    private WaitlistEntryRepository waitlistEntryRepository;

    @Mock
    private OrderFollowupTaskRepository followupTasks;

    @InjectMocks
    private SeckillEligibilityService seckillEligibilityService;

    @Test
    void pendingQualificationBlocksRepurchase() {
        when(activityRepository.findById(10L)).thenReturn(Optional.of(onSaleActivity()));
        when(followupTasks.existsPendingQualification(10L, 1L)).thenReturn(true);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> seckillEligibilityService.check(fanUser(), 10L));
        assertEquals("购买资格正在更新，请稍后再试", error.getReason());
    }

    @Test
    void fanCanSeckillWhenActivityIsOnSale() {
        when(activityRepository.findById(10L))
                .thenReturn(Optional.of(onSaleActivity()));

        ActivityEntity activity = seckillEligibilityService.check(
                fanUser(),
                10L
        );

        assertEquals(10L, activity.getId());
    }

    @Test
    void merchantCannotJoinSeckill() {
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillEligibilityService.check(
                        new LoginUser(2L, "merchant01", UserRole.MERCHANT),
                        10L
                )
        );

        assertEquals("只有粉丝账号可以参与抢购", exception.getReason());
    }

    @Test
    void cannotSeckillWhenActivityDoesNotExist() {
        when(activityRepository.findById(10L)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillEligibilityService.check(fanUser(), 10L)
        );

        assertEquals("活动不存在", exception.getReason());
    }

    @Test
    void cannotSeckillWhenActivityIsNotPublished() {
        ActivityEntity activity = onSaleActivity();
        activity.setStatus(ActivityStatus.APPROVED);
        when(activityRepository.findById(10L))
                .thenReturn(Optional.of(activity));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillEligibilityService.check(fanUser(), 10L)
        );

        assertEquals("活动暂未发布", exception.getReason());
    }

    @Test
    void activityCannotBeSeckilledBeforeSaleStart() {
        ActivityEntity activity = onSaleActivity();
        activity.setSaleStartTime(LocalDateTime.now().plusMinutes(1));
        activity.setSaleEndTime(LocalDateTime.now().plusHours(1));

        when(activityRepository.findById(10L))
                .thenReturn(Optional.of(activity));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillEligibilityService.check(fanUser(), 10L)
        );

        assertEquals("抢购尚未开始", exception.getReason());
    }

    @Test
    void activityCannotBeSeckilledAfterSaleEnd() {
        ActivityEntity activity = onSaleActivity();
        activity.setSaleStartTime(LocalDateTime.now().minusHours(1));
        activity.setSaleEndTime(LocalDateTime.now().minusMinutes(1));

        when(activityRepository.findById(10L))
                .thenReturn(Optional.of(activity));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillEligibilityService.check(fanUser(), 10L)
        );

        assertEquals("抢购已结束", exception.getReason());
    }

    @Test
    void userCannotSeckillAgainWhenOrderAlreadyExists() {
        when(activityRepository.findById(10L))
                .thenReturn(Optional.of(onSaleActivity()));
        when(orderRepository.existsByActivityIdAndUserIdAndStatusIn(
                10L, 1L, List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID)
        ))
                .thenReturn(true);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillEligibilityService.check(fanUser(), 10L)
        );

        assertEquals("你已有待付款或已付款订单，不能重复抢购", exception.getReason());
    }

    @Test
    void closedOrderDoesNotBlockNewSeckill() {
        when(activityRepository.findById(10L))
                .thenReturn(Optional.of(onSaleActivity()));
        ActivityEntity activity = seckillEligibilityService.check(fanUser(), 10L);

        assertEquals(10L, activity.getId());
    }

    @Test
    void activeWaitlistBlocksNewSeckill() {
        when(activityRepository.findById(10L)).thenReturn(Optional.of(onSaleActivity()));
        when(waitlistEntryRepository.existsByActivityIdAndUserIdAndStatusIn(
                10L, 1L, List.of(WaitlistStatus.WAITING, WaitlistStatus.OFFERED)
        )).thenReturn(true);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillEligibilityService.check(fanUser(), 10L)
        );

        assertEquals("你正在候补或已获得付款资格，不能重复抢购", exception.getReason());
    }

    @Test
    void userCannotSubmitDuplicateSeckillRequest() {
        when(activityRepository.findById(10L))
                .thenReturn(Optional.of(onSaleActivity()));
        when(seckillRequestRepository.existsByActivityIdAndUserIdAndStatusIn(
                10L, 1L, List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING)
        ))
                .thenReturn(true);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillEligibilityService.check(fanUser(), 10L)
        );

        assertEquals("你已提交本场抢购请求，请等待处理结果", exception.getReason());
    }

    private LoginUser fanUser() {
        return new LoginUser(1L, "fan01", UserRole.FAN);
    }

    private ActivityEntity onSaleActivity() {
        ActivityEntity activity = new ActivityEntity();
        activity.setId(10L);
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(LocalDateTime.now().minusMinutes(1));
        activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
        return activity;
    }
}
