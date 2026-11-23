package com.album.last.activity.controller;

import com.album.last.activity.service.FanActivityListService;
import com.album.last.common.ApiResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/activities")
@AllArgsConstructor
public class FanActivityListController {

    private final FanActivityListService fanActivityListService;

    /**
     * 分页查询活动列表。
     *
     * 请求示例：
     *
     * GET /api/activities?page=0&size=10
     *
     * GET /api/activities?keyword=春日&page=0&size=10
     */
    @GetMapping
    public ResponseEntity<
            ApiResponse<FanActivityListService.ActivityPageResponse>
    > list(
            @RequestParam(
                    value = "keyword",
                    required = false
            )
            String keyword,

            @RequestParam(
                    value = "page",
                    defaultValue = "0"
            )
            int page,

            @RequestParam(
                    value = "size",
                    defaultValue = "10"
            )
            int size
    ) {
        FanActivityListService.ActivityPageResponse response =
                fanActivityListService.getActivities(
                        keyword,
                        page,
                        size
                );

        return ResponseEntity.ok(
                ApiResponse.success(response)
        );
    }
}