package com.album.last.album.service;

import com.album.last.activity.ActivityRepository;
import com.album.last.album.*;
import com.album.last.album.dto.AlbumCreateRequest;
import com.album.last.album.dto.AlbumTrackRequest;
import com.album.last.album.vo.AlbumResponse;
import com.album.last.album.vo.AlbumTrackResponse;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@AllArgsConstructor
public class AlbumService {

    private final AlbumRepository albumRepository;
    private final AlbumTrackRepository albumTrackRepository;
    private final MerchantRepository merchantRepository;
    private final ActivityRepository activityRepository;

    /**
     * 商家创建专辑草稿。
     */
    @Transactional
    public AlbumResponse create(
            LoginUser loginUser,
            AlbumCreateRequest request
    ) {
        MerchantEntity merchant = getActiveMerchant(loginUser);

        AlbumEntity album = new AlbumEntity();
        album.setMerchantId(merchant.getId());
        album.setName(request.getName());
        album.setArtistName(request.getArtistName());
        album.setDescription(request.getDescription());
        album.setCoverUrl(request.getCoverUrl());
        album.setStatus(AlbumStatus.DRAFT);

        AlbumEntity savedAlbum = albumRepository.save(album);

        replaceTracks(savedAlbum.getId(), request.getTracks());

        return toResponse(savedAlbum);
    }

    /**
     * 商家更新专辑草稿。
     */
    @Transactional
    public AlbumResponse update(
            LoginUser loginUser,
            Long albumId,
            AlbumCreateRequest request
    ) {
        MerchantEntity merchant = getActiveMerchant(loginUser);
        AlbumEntity album = getMyAlbum(merchant.getId(), albumId);

        if (album.getStatus() != AlbumStatus.DRAFT
                && album.getStatus() != AlbumStatus.REJECTED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "当前状态不能修改专辑"
            );
        }

        album.setName(request.getName());
        album.setArtistName(request.getArtistName());
        album.setDescription(request.getDescription());
        album.setCoverUrl(request.getCoverUrl());

        AlbumEntity savedAlbum = albumRepository.save(album);

        replaceTracks(savedAlbum.getId(), request.getTracks());

        return toResponse(savedAlbum);
    }


    /**
     * 商家查看自己创建的专辑列表。
     */
    public List<AlbumResponse> listMyAlbums(LoginUser loginUser) {
        MerchantEntity merchant = getActiveMerchant(loginUser);

        return albumRepository
                .findByMerchantIdOrderByCreatedAtDesc(merchant.getId())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * 商家提交专辑审核。
     */
    @Transactional
    public AlbumResponse submitForReview(LoginUser loginUser, Long albumId) {
        MerchantEntity merchant = getActiveMerchant(loginUser);
        AlbumEntity album = getMyAlbum(merchant.getId(), albumId);

        if (album.getStatus() != AlbumStatus.DRAFT
                && album.getStatus() != AlbumStatus.REJECTED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "当前状态不能提交审核"
            );
        }

        album.setStatus(AlbumStatus.PENDING_REVIEW);
        album.setRejectReason(null);

        return toResponse(albumRepository.save(album));
    }

    /**
     * 管理员查看所有专辑，按创建时间升序排列。
     */
    public List<AlbumResponse> listByStatus(AlbumStatus status, int page, int size) {
        return toResponses(albumRepository.findByStatusOrderByCreatedAtAsc(status, com.album.last.common.PageLimits.of(page, size)));
    }
    public List<AlbumResponse> listMyAlbums(LoginUser user, int page, int size) {
        return toResponses(albumRepository.findByMerchantIdOrderByCreatedAtDesc(getActiveMerchant(user).getId(), com.album.last.common.PageLimits.of(page, size)));
    }
    private List<AlbumResponse> toResponses(List<AlbumEntity> albums) {
        if (albums.isEmpty()) return List.of();
        var tracks = albumTrackRepository.findByAlbumIdInOrderByTrackNoAsc(albums.stream().map(AlbumEntity::getId).toList())
                .stream().collect(java.util.stream.Collectors.groupingBy(AlbumTrackEntity::getAlbumId));
        return albums.stream().map(a -> AlbumResponse.from(a, tracks.getOrDefault(a.getId(), List.of()).stream().map(AlbumTrackResponse::from).toList())).toList();
    }
    public List<AlbumResponse> listByStatus(AlbumStatus status) {
        return albumRepository.findByStatusOrderByCreatedAtAsc(status)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * 管理员批准专辑。
     */
    @Transactional
    public AlbumResponse approve(Long albumId) {
        AlbumEntity album = getPendingReviewAlbum(albumId);

        album.setStatus(AlbumStatus.APPROVED);
        album.setRejectReason(null);

        return toResponse(albumRepository.save(album));
    }

    /**
     * 管理员驳回专辑。
     */
    @Transactional
    public AlbumResponse reject(Long albumId, String reason) {
        AlbumEntity album = getPendingReviewAlbum(albumId);

        album.setStatus(AlbumStatus.REJECTED);
        album.setRejectReason(reason.trim());

        return toResponse(albumRepository.save(album));
    }

    /**
     * 商家下架已经审核通过的专辑。
     * 不删除数据，只将状态改为 OFF_SHELF。
     */
    @Transactional
    public AlbumResponse offShelf(
            LoginUser loginUser,
            Long albumId
    ) {
        MerchantEntity merchant = getActiveMerchant(loginUser);
        AlbumEntity album = getMyAlbum(merchant.getId(), albumId);

        if (album.getStatus() != AlbumStatus.APPROVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "只有审核通过的专辑可以下架"
            );
        }

        if (activityRepository.existsByAlbumIdAndStatusNotIn(albumId, java.util.List.of(com.album.last.activity.ActivityStatus.FINISHED, com.album.last.activity.ActivityStatus.CANCELLED))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "该专辑已关联活动，请先处理关联活动"
            );
        }

        album.setStatus(AlbumStatus.OFF_SHELF);

        return toResponse(albumRepository.save(album));
    }
    /**
     * 替换专辑曲目。
     */
    private void replaceTracks(
            Long albumId,
            List<AlbumTrackRequest> requestTracks
    ) {
        List<AlbumTrackRequest> tracks = requestTracks == null
                ? List.of()
                : requestTracks;

        validateTracks(tracks);

        albumTrackRepository.deleteByAlbumId(albumId);
        // 立刻把前面“删除旧曲目”的操作真正发送给 MySQL 执行。
        albumTrackRepository.flush();

        List<AlbumTrackEntity> entities = tracks.stream()
                .map(track -> {
                    AlbumTrackEntity entity = new AlbumTrackEntity();
                    entity.setAlbumId(albumId);
                    entity.setTrackNo(track.getTrackNo());
                    entity.setTitle(track.getTitle().trim());

                    String duration = track.getDuration();
                    entity.setDuration(
                            duration == null || duration.isBlank()
                                    ? null
                                    : duration.trim()
                    );

                    return entity;
                })
                .toList();

        albumTrackRepository.saveAll(entities);
    }

    /**
     * 验证专辑曲目。
     */
    private void validateTracks(List<AlbumTrackRequest> tracks) {
        if (tracks.size() > 50) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "一张专辑最多设置 50 首曲目"
            );
        }

        Set<Integer> trackNos = new HashSet<>();

        for (AlbumTrackRequest track : tracks) {
            if (track == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "曲目不能为空");
            }
            if (track.getTrackNo() == null || track.getTrackNo() < 1) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "曲序必须从 1 开始"
                );
            }

            if (!trackNos.add(track.getTrackNo())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "曲序不能重复"
                );
            }
        }

        for (int trackNo = 1; trackNo <= tracks.size(); trackNo++) {
            if (!trackNos.contains(trackNo)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "曲序必须从 1 开始连续编号"
                );
            }
        }
    }

    /**
     * 将专辑实体转换为响应对象。
     * @param album 专辑实体
     * @return 专辑响应对象
     */
    private AlbumResponse toResponse(AlbumEntity album) {
        List<AlbumTrackResponse> tracks = albumTrackRepository
                .findByAlbumIdOrderByTrackNoAsc(album.getId())
                .stream()
                .map(AlbumTrackResponse::from)
                .toList();

        return AlbumResponse.from(album, tracks);
    }

    /**
     * 获取商家自己的专辑。
     * @param merchantId 商家ID
     * @param albumId 专辑ID
     * @return 专辑实体
     */
    private AlbumEntity getMyAlbum(Long merchantId, Long albumId) {
        AlbumEntity album = albumRepository.findByIdForUpdate(albumId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "专辑不存在"));

        if (!album.getMerchantId().equals(merchantId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权操作该专辑"
            );
        }

        return album;
    }

    /**
     * 获取待审核的专辑。
     * @param albumId 专辑ID
     * @return 专辑实体
     */
    private AlbumEntity getPendingReviewAlbum(Long albumId) {
        AlbumEntity album = albumRepository.findByIdForUpdate(albumId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "专辑不存在"));

        if (album.getStatus() != AlbumStatus.PENDING_REVIEW) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "只有待审核专辑可以执行审核操作"
            );
        }

        return album;
    }

    /**
     * 获取专辑实体。
     * @param albumId 专辑ID
     * @return 专辑实体
     */
    private AlbumEntity getAlbum(Long albumId) {
        return albumRepository.findById(albumId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "专辑不存在"
                ));
    }

    /**
     * 获取活跃商家实体。
     * @param loginUser 登录用户
     * @return 活跃商家实体
     */
    private MerchantEntity getActiveMerchant(LoginUser loginUser) {
        MerchantEntity merchant = merchantRepository
                .findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家资料不存在"
                ));

        if (merchant.getStatus() != MerchantStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "商家当前不是正常经营状态"
            );
        }

        return merchant;
    }
}
