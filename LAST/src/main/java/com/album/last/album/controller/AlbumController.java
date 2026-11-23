package com.album.last.album.controller;

import com.album.last.album.service.AlbumService;
import com.album.last.album.dto.AlbumCreateRequest;
import com.album.last.album.vo.AlbumResponse;
import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/merchant/albums")
@AllArgsConstructor
public class AlbumController {

    private final AlbumService albumService;

    /**
     * 创建专辑草稿
     * @param loginUser
     * @param request
     * @return
     */
    @PostMapping
    public ResponseEntity<ApiResponse<AlbumResponse>> create(
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody AlbumCreateRequest request
    ) {
        AlbumResponse response = albumService.create(loginUser, request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success("专辑草稿创建成功", response));
    }

    /**
     * 修改专辑草稿或已驳回专辑。
     */
    @PutMapping("/{albumId}")
    public ResponseEntity<ApiResponse<AlbumResponse>> update(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long albumId,
            @Valid @RequestBody AlbumCreateRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "专辑草稿修改成功",
                albumService.update(loginUser, albumId, request)
        ));
    }

    /**
     * 查询我的专辑列表
     * @param loginUser
     * @return
     */
    @GetMapping
    public ResponseEntity<ApiResponse<List<AlbumResponse>>> listMyAlbums(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size
    ) {
        List<AlbumResponse> responses = albumService
                .listMyAlbums(loginUser, page, size);

        return ResponseEntity.ok(
                ApiResponse.success(responses)
        );
    }

    /**
     * 提交专辑审核。草稿和已驳回的专辑可以提交。
     */
    @PostMapping("/{albumId}/submit-review")
    public ResponseEntity<ApiResponse<AlbumResponse>> submitForReview(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long albumId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "已提交审核",
                albumService.submitForReview(loginUser, albumId)
        ));
    }

    /**
     * 下架审核通过且没有关联活动的专辑。
     */
    @PostMapping("/{albumId}/off-shelf")
    public ResponseEntity<ApiResponse<AlbumResponse>> offShelf(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long albumId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "专辑已下架",
                albumService.offShelf(loginUser, albumId)
        ));
    }
}
