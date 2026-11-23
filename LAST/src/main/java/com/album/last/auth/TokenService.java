package com.album.last.auth;

import com.album.last.user.UserEntity;
import com.album.last.user.UserRepository;
import lombok.AllArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@AllArgsConstructor
public class TokenService {

    private static final String TOKEN_KEY_PREFIX = "login:token:";

    private final StringRedisTemplate stringRedisTemplate;
    private final UserRepository userRepository;

    /**
     * 创建登录 token，并保存到 Redis。
     */
    public String createToken(UserEntity user) {
        String token = UUID.randomUUID().toString().replace("-", "");

        stringRedisTemplate.opsForValue().set(
                TOKEN_KEY_PREFIX + token,
                user.getId().toString(),
                7,
                TimeUnit.DAYS
        );

        return token;
    }

    /**
     * 根据 token 查询当前登录用户。
     */
    public Optional<LoginUser> findLoginUser(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }

        String userId = stringRedisTemplate.opsForValue()
                .get(TOKEN_KEY_PREFIX + token);

        if (userId == null) {
            return Optional.empty();
        }

        final long id;
        try { id = Long.parseLong(userId); }
        catch (NumberFormatException invalid) { return Optional.empty(); }
        return userRepository.findById(id)
                .filter(UserEntity::getEnabled)
                .map(user -> new LoginUser(
                        user.getId(),
                        user.getUsername(),
                        user.getRole()
                ));
    }

    /**
     * 从请求头中提取 token。
     *
     * 例如：Bearer abc123
     */
    public String extractToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return null;
        }

        return authorization.substring(7);
    }

    /**
     * 退出登录：删除 Redis 中的 token。
     */
    public void deleteToken(String token) {
        if (token != null && !token.isBlank()) {
            stringRedisTemplate.delete(TOKEN_KEY_PREFIX + token);
        }
    }
}