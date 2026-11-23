package com.album.last.album.controller;

import com.album.last.album.service.AlbumCoverStorageService;
import com.album.last.album.vo.CoverUploadResponse;
import com.album.last.common.ApiResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/merchant/uploads")
@AllArgsConstructor
public class AlbumCoverUploadController {

    private final AlbumCoverStorageService albumCoverStorageService;

    @PostMapping(value = "/covers", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<CoverUploadResponse>> uploadCover(
            @RequestParam("file") MultipartFile file
    ) {
        return ResponseEntity.ok(
                ApiResponse.success("封面上传成功", albumCoverStorageService.store(file))
        );
    }
}
