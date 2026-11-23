package com.album.last.auth;

import com.album.last.auth.dto.LoginRequest;
import com.album.last.auth.dto.RegisterRequest;
import com.album.last.auth.vo.LoginResponse;
import com.album.last.user.UserEntity;
import com.album.last.user.UserRepository;
import com.album.last.user.UserRole;
import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@AllArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;

    /**
     * 注册
     * @param request
     */
    @Transactional
    public void register(RegisterRequest request) {
        PasswordPolicy.validate(request.getPassword());
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "账号已存在"
            );
        }

        UserEntity user = new UserEntity();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRole(UserRole.FAN);

        try { userRepository.saveAndFlush(user); }
        catch (org.springframework.dao.DataIntegrityViolationException failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.sql.SQLException sql && (sql.getErrorCode() == 1062 || "23505".equals(sql.getSQLState())))
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "账号已存在，请更换账号", failure);
            }
            throw failure;
        }
    }

    /**
     * 登录
     * @param request
     * @return
     */
    public LoginResponse login(LoginRequest request) {
        PasswordPolicy.validate(request.getPassword());
        UserEntity user = userRepository.findByUsername(request.getUsername())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "账号或密码错误"
                ));

        if (!user.getEnabled()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "账号已被停用"
            );
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "账号或密码错误"
            );
        }

        String token = tokenService.createToken(user);

        return new LoginResponse(
                user.getId(),
                user.getUsername(),
                user.getRole(),
                token
        );
    }
}
