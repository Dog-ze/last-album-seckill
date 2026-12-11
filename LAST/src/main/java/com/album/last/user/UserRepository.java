package com.album.last.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.time.LocalDateTime;

public interface UserRepository extends JpaRepository<UserEntity, Long> {

    java.util.List<UserEntity> findByRoleAndEnabledTrue(UserRole role);

    long countByRoleAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(UserRole role, LocalDateTime start, LocalDateTime end);

    /**
     * 检查账号是否已经被注册。
     * @param username
     * @return
     */
    boolean existsByUsername(String username);

    /**
     * 根据账号查用户，用于登录。
     * @param username
     * @return
     */
    Optional<UserEntity> findByUsername(String username);
}
