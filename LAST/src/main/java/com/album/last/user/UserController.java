package com.album.last.user;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class UserController {

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<LoginUser>> getCurrentUser(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(loginUser));
    }
}
