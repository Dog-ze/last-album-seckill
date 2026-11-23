package com.album.last.platformadmin;

import com.album.last.album.service.AlbumService;
import com.album.last.album.AlbumStatus;
import com.album.last.album.dto.AlbumRejectRequest;
import com.album.last.album.vo.AlbumResponse;
import com.album.last.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 平台管理员的专辑审核接口。
 */
@RestController
@RequestMapping("/api/admin/albums")
@AllArgsConstructor
public class AlbumAdminController {

    private final AlbumService albumService;

    /**
     * 列出待审核的专辑
     * @param status
     * @return
     */
    @GetMapping
    public ResponseEntity<ApiResponse<List<AlbumResponse>>> list(
            @RequestParam(defaultValue = "PENDING_REVIEW") AlbumStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                albumService.listByStatus(status, page, size)
        ));
    }

    /**
     * 审核通过
     * @param albumId
     * @return
     */
    @PostMapping("/{albumId}/approve")
    public ResponseEntity<ApiResponse<AlbumResponse>> approve(
            @PathVariable Long albumId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "专辑审核通过",
                albumService.approve(albumId)
        ));
    }

    /**
     * 驳回
     * @param albumId
     * @param request
     * @return
     */
    @PostMapping("/{albumId}/reject")
    public ResponseEntity<ApiResponse<AlbumResponse>> reject(
            @PathVariable Long albumId,
            @Valid @RequestBody AlbumRejectRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "已驳回专辑审核",
                albumService.reject(albumId, request.getReason())
        ));
    }
}
