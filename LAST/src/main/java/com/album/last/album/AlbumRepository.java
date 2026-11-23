package com.album.last.album;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AlbumRepository extends JpaRepository<AlbumEntity, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select a from AlbumEntity a where a.id = :id")
    java.util.Optional<AlbumEntity> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id);

    /**
     * 查询指定商家 ID 的所有数据，并按创建时间倒序排列。
     * @param merchantId
     * @return
     */
    List<AlbumEntity> findByMerchantIdOrderByCreatedAtDesc(Long merchantId);

    /**
     * 按专辑审核状态查询，并按提交/创建时间从早到晚展示。
     */
    List<AlbumEntity> findByStatusOrderByCreatedAtAsc(AlbumStatus status);
    List<AlbumEntity> findByStatusOrderByCreatedAtAsc(AlbumStatus status, org.springframework.data.domain.Pageable pageable);
    List<AlbumEntity> findByMerchantIdOrderByCreatedAtDesc(Long merchantId, org.springframework.data.domain.Pageable pageable);
}
