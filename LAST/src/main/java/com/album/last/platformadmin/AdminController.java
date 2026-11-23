package com.album.last.platformadmin;

import com.album.last.common.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.List;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final DashboardStatisticsService statistics;

    public AdminController(DashboardStatisticsService statistics) {
        this.statistics = statistics;
    }

    @GetMapping("/dashboard/registrations")
    public ApiResponse<List<DashboardStatisticsService.DailyCount>> registrations() {
        return ApiResponse.success(statistics.lastSevenDays(LocalDate.now()));
    }

    /**
     * 测试管理员权限
     * @return
     */
    @GetMapping("/ping")
    public ResponseEntity<ApiResponse<Map<String, String>>> ping() {
        return ResponseEntity.ok(
                ApiResponse.success(Map.of("message", "管理员接口访问成功"))
        );
    }
}
