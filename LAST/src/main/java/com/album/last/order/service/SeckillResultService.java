package com.album.last.order.service;

import com.album.last.auth.LoginUser;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.order.seckill.vo.SeckillResultResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@AllArgsConstructor
public class SeckillResultService {

    private final SeckillRequestRepository seckillRequestRepository;

    /**
     * 查询秒杀请求结果。
     * @param loginUser
     * @param requestId
     * @return
     */
    public SeckillResultResponse getResult(
            LoginUser loginUser,
            String requestId
    ) {
        SeckillRequestEntity request = seckillRequestRepository
                .findByRequestId(requestId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "抢购请求不存在"
                ));

        if (!request.getUserId().equals(loginUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权查看该抢购结果"
            );
        }

        return new SeckillResultResponse(
                request.getRequestId(),
                request.getActivityId(),
                request.getStatus() == SeckillRequestStatus.COMPENSATING
                        ? SeckillRequestStatus.PROCESSING : request.getStatus(),
                request.getOrderId(),
                buildMessage(request)
        );
    }

    /**
     * 构建抢购结果消息。
     * @param request
     * @return
     */
    private String buildMessage(SeckillRequestEntity request) {
        if (Boolean.TRUE.equals(request.getReviewRequired())) return "购买资格需要人工核对，请联系客服并提供请求编号：" + request.getRequestId();
        if (request.getStatus() == SeckillRequestStatus.COMPENSATING) {
            return "正在处理重复请求，请稍后刷新";
        }
        if (request.getStatus() == SeckillRequestStatus.PROCESSING) {
            return "订单正在生成，请稍后刷新";
        }

        if (request.getStatus() == SeckillRequestStatus.SUCCESS) {
            return "订单创建成功，请在 15 分钟内完成付款";
        }

        return request.getFailureReason() == null
                ? "抢购处理失败"
                : request.getFailureReason();
    }
}