package com.album.last.order.service;

import com.album.last.auth.LoginUser;
import com.album.last.order.config.SeckillRabbitConfig;
import com.album.last.order.seckill.SeckillRedisResult;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.order.seckill.message.SeckillMessage;
import com.album.last.order.seckill.vo.SeckillResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@lombok.extern.slf4j.Slf4j
@Service
@AllArgsConstructor
public class SeckillService {

    private final SeckillEligibilityService seckillEligibilityService;
    private final DurableReservationService seckillRedisService;
    private final SeckillRequestRepository seckillRequestRepository;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final SeckillFailureService failureService;

    /**
     * 执行抢购。
     *
     * 通过后返回抢购请求 ID。
     * 本方法预占库存、保存请求并发送异步建单消息。
     */
    public SeckillResponse seckill(
            LoginUser loginUser,
            Long activityId
    ) {
        // NEVER also starts transaction synchronization, which can retain an
        // EntityManager from a nontransactional query while a later transaction
        // waits for another connection. Keep this orchestrator outside both.
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                || org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new org.springframework.transaction.IllegalTransactionStateException(
                    "Seckill orchestration must run outside transaction synchronization");
        }
        seckillEligibilityService.check(loginUser, activityId);

        if (seckillRedisService.isDefinitelySoldOut(activityId, loginUser.getId())) {
            return buildRedisFailedResponse(activityId, SeckillRedisResult.SOLD_OUT);
        }

        String requestId = UUID.randomUUID().toString().replace("-", "");
        SeckillMessage message = new SeckillMessage(requestId, activityId, loginUser.getId());
        // The repository transaction must commit BEFORE any Redis reservation.
        // If commit outcome is unknown we stop here without mutating Redis.
        createProcessingRequest(requestId, activityId, loginUser.getId());
        try {
            SeckillRedisResult result = seckillRedisService.trySeckill(requestId, activityId, loginUser.getId());
            if (result != SeckillRedisResult.SUCCESS) {
                // A definitive Lua rejection did not reserve stock. The database
                // terminal state fences later calls; no exclusive activity lock is needed.
                rejectUnreserved(requestId, "预占未成功：" + result.name());
                return buildRedisFailedResponse(activityId, result);
            }
            int confirmed = seckillRequestRepository.confirmReservation(requestId,
                    SeckillRequestStatus.PROCESSING, java.time.LocalDateTime.now());
            if (confirmed != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "请求已被取消，请重新查询状态");
            }
            rabbitTemplate.convertAndSend(SeckillRabbitConfig.SECKILL_EXCHANGE,
                    SeckillRabbitConfig.SECKILL_ROUTING_KEY, objectMapper.writeValueAsString(message));
            return new SeckillResponse(activityId, SeckillRedisResult.SUCCESS, requestId, "请求已受理，订单正在创建");
        } catch (ReservationNotAttemptedException exception) {
            rejectUnreserved(requestId, exception.getReason());
            throw exception;
        } catch (JsonProcessingException exception) {
            compensate(message, exception);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "订单提交失败", exception);
        } catch (RuntimeException exception) {
            // Cancellation fences even a reservation whose Redis response was lost.
            compensate(message, exception);
            throw exception;
        }
    }

    private void rejectUnreserved(String requestId, String reason) {
        try {
            String detail = reason == null ? "未执行库存预占" : reason.substring(0, Math.min(200, reason.length()));
            seckillRequestRepository.rejectUnreserved(requestId, SeckillRequestStatus.PROCESSING,
                    SeckillRequestStatus.FAILED, detail, java.time.LocalDateTime.now());
        } catch (RuntimeException failure) {
            // A failed/unknown database commit remains discoverable by cleanup.
            // Redis was not modified; do not synchronously queue for activity compensation.
            log.error("Unreserved request requires cleanup: requestId={}", requestId, failure);
        }
    }

    /**
     * 创建抢购请求，状态为 PROCESSING。
     *
     * 立即保存抢购请求，保存成功后再发送建单消息。
     */
    private SeckillRequestEntity createProcessingRequest(
            String requestId, Long activityId,
            Long userId
    ) {
        SeckillRequestEntity request = new SeckillRequestEntity();
        request.setRequestId(requestId);
        request.setActivityId(activityId);
        request.setUserId(userId);
        request.setStatus(SeckillRequestStatus.PROCESSING);
        request.setReservationTracked(true);
        request.setReservationConfirmed(false);

        // 立即保存抢购请求，保存成功后再发送建单消息。
        return seckillRequestRepository.saveAndFlush(request);
    }

    private void compensate(SeckillMessage message, Exception original) {
        try {
            failureService.markFailedAndRollback(message, "提交结果异常，取消未完成请求");
        } catch (RuntimeException compensationError) {
            if (compensationError != original) original.addSuppressed(compensationError);
            log.error("Compensation pending: requestId={}, activityId={}, userId={}",
                    message.requestId(), message.activityId(), message.userId(), compensationError);
        }
    }

    /**
     * 构建 Redis 抢购失败响应。
     */
    private SeckillResponse buildRedisFailedResponse(
            Long activityId,
            SeckillRedisResult result
    ) {
        return switch (result) {
            case SOLD_OUT -> new SeckillResponse(
                    activityId,
                    result,
                    null,
                    "本次活动已售罄"
            );

            case DUPLICATE -> new SeckillResponse(
                    activityId,
                    result,
                    null,
                    "你已参与本场抢购，请勿重复操作"
            );

            case STOCK_NOT_INITIALIZED -> new SeckillResponse(
                    activityId,
                    result,
                    null,
                    "活动库存暂未准备完成，请稍后再试"
            );

            case SUCCESS -> throw new IllegalStateException(
                    "SUCCESS 不应进入失败结果处理"
            );
        };
    }
}
