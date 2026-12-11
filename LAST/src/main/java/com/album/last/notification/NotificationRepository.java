package com.album.last.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {

    org.springframework.data.domain.Slice<NotificationEntity> findByUserIdAndTypeOrderByIdDesc(
            Long userId, NotificationType type, org.springframework.data.domain.Pageable pageable);

    /**
     * 查询某个用户某种类型下，最新的一条未读通知。
     * @param userId
     * @param type
     * @return
     */
    Optional<NotificationEntity> findFirstByUserIdAndTypeAndReadAtIsNullOrderByCreatedAtDesc(
            Long userId,
            NotificationType type
    );
}
