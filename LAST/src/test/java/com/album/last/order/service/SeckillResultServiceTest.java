package com.album.last.order.service;

import com.album.last.auth.LoginUser;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.order.seckill.vo.SeckillResultResponse;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SeckillResultServiceTest {

    @Mock private SeckillRequestRepository seckillRequestRepository;
    @InjectMocks private SeckillResultService seckillResultService;

    @Test
    void ownerCanSeeSuccessfulOrderResult() {
        SeckillRequestEntity request = request(SeckillRequestStatus.SUCCESS);
        request.setOrderId(88L);
        when(seckillRequestRepository.findByRequestId("request-1")).thenReturn(Optional.of(request));

        SeckillResultResponse response = seckillResultService.getResult(fanUser(1L), "request-1");

        assertEquals(SeckillRequestStatus.SUCCESS, response.getStatus());
        assertEquals(88L, response.getOrderId());
        assertEquals("订单创建成功，请在 15 分钟内完成付款", response.getMessage());
    }

    @Test
    void nonOwnerCannotSeeAnotherUsersSeckillResult() {
        when(seckillRequestRepository.findByRequestId("request-1"))
                .thenReturn(Optional.of(request(SeckillRequestStatus.PROCESSING)));

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> seckillResultService.getResult(fanUser(2L), "request-1"));

        assertEquals("无权查看该抢购结果", exception.getReason());
    }

    @Test
    void failedResultReturnsStoredFailureReason() {
        SeckillRequestEntity request = request(SeckillRequestStatus.FAILED);
        request.setFailureReason("订单创建失败，请稍后重试");
        when(seckillRequestRepository.findByRequestId("request-1")).thenReturn(Optional.of(request));

        SeckillResultResponse response = seckillResultService.getResult(fanUser(1L), "request-1");

        assertEquals("订单创建失败，请稍后重试", response.getMessage());
    }

    @Test
    void duplicateCompensationRemainsProcessingUntilStockIsReturned() {
        when(seckillRequestRepository.findByRequestId("request-1"))
                .thenReturn(Optional.of(request(SeckillRequestStatus.COMPENSATING)));
        var result = seckillResultService.getResult(fanUser(1L), "request-1");
        assertEquals(SeckillRequestStatus.PROCESSING, result.getStatus());
        assertEquals("正在处理重复请求，请稍后刷新", result.getMessage());
    }

    private LoginUser fanUser(Long userId) { return new LoginUser(userId, "fan" + userId, UserRole.FAN); }
    private SeckillRequestEntity request(SeckillRequestStatus status) {
        SeckillRequestEntity request = new SeckillRequestEntity();
        request.setRequestId("request-1"); request.setActivityId(10L); request.setUserId(1L);
        request.setStatus(status); return request;
    }
}
