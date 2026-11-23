package com.album.last.auth;

import com.album.last.user.UserRole;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class LoginUser {

    private Long id;

    private String username;

    private UserRole role;
}