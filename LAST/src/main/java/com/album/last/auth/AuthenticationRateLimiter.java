package com.album.last.auth;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Shared across instances; do not trust client-supplied forwarding headers. */
@Service @RequiredArgsConstructor
public class AuthenticationRateLimiter {
    private final StringRedisTemplate redis;
    private static final DefaultRedisScript<Long> LIMIT = new DefaultRedisScript<>("""
        local count = redis.call('INCR', KEYS[1])
        if count == 1 then redis.call('EXPIRE', KEYS[1], 60) end
        return count
        """, Long.class);
    public boolean allow(String address) {
        String key;
        try { key = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(address.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        Long count = redis.execute(LIMIT, List.of("auth:rate:" + key));
        if (count == null) throw new org.springframework.dao.DataAccessResourceFailureException("Rate limit storage unavailable");
        return count <= 30;
    }
}
