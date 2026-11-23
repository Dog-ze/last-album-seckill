package com.album.last.album;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AlbumTrackRepository extends JpaRepository<AlbumTrackEntity, Long> {

    /**
     * 根据专辑ID查找专辑曲目，并按曲目编号升序排列。
     * @param albumId
     * @return
     */
    List<AlbumTrackEntity> findByAlbumIdOrderByTrackNoAsc(Long albumId);

    /**
     * 根据专辑ID删除专辑曲目。
     * @param albumId
     */
    void deleteByAlbumId(Long albumId);
    List<AlbumTrackEntity> findByAlbumIdInOrderByTrackNoAsc(java.util.Collection<Long> ids);
}
