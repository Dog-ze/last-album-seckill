package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.order.seckill.vo.SeckillResponse;
import com.album.last.order.seckill.vo.SeckillResultResponse;
import com.album.last.order.service.SeckillResultService;
import com.album.last.order.service.SeckillService;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@AllArgsConstructor
public class SeckillController {

    private final SeckillService seckillService;
    private final SeckillResultService seckillResultService;

    /**
     * 执行秒杀。
     * @param loginUser
     * @param activityId
     * @return
     */
    @PostMapping("/activities/{activityId}/seckill")
    public ResponseEntity<ApiResponse<SeckillResponse>> seckill(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long activityId
    ) {
        SeckillResponse response = seckillService.seckill(
                loginUser,
                activityId
        );

        return ResponseEntity.ok(
                ApiResponse.success(response.getMessage(), response)
        );
    }

    /**
     * 查询秒杀请求结果。
     * @param loginUser
     * @param requestId
     * @return
     */
    @GetMapping("/seckill/results/{requestId}")
    public ResponseEntity<ApiResponse<SeckillResultResponse>> getResult(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable String requestId
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        seckillResultService.getResult(loginUser, requestId)
                )
        );
    }
}
