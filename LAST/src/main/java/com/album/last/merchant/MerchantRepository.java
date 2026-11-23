package com.album.last.merchant;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;

public interface MerchantRepository extends JpaRepository<MerchantEntity, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select m from MerchantEntity m where m.id = :id")
    Optional<MerchantEntity> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id);

    long countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(LocalDateTime start, LocalDateTime end);

    /**
     * 按用户 ID 查找其对应的商家资料
     * @param userId
     * @return
     */
    Optional<MerchantEntity> findByUserId(Long userId);

    /**
     * 按审核状态查找商家，并按创建时间升序排列
     * @param status
     * @return
     */
    List<MerchantEntity> findByStatusOrderByCreatedAtAsc(MerchantStatus status);
    List<MerchantEntity> findByStatusOrderByCreatedAtAsc(MerchantStatus status, org.springframework.data.domain.Pageable pageable);
    long countByStatus(MerchantStatus status);
}
