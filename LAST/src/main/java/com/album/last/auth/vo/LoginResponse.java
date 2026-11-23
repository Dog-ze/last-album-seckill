package com.album.last.auth.vo;

import com.album.last.user.UserRole;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class LoginResponse {

    private Long id;

    private String username;

    private UserRole role;

    private String token;
}