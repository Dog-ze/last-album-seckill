package com.album.last.album.vo;

import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@AllArgsConstructor
public class AlbumResponse {

    private Long id;

    private Long merchantId;

    private String name;

    private String artistName;

    private String description;

    private String coverUrl;

    private List<AlbumTrackResponse> tracks;

    private AlbumStatus status;

    private String rejectReason;

    private LocalDateTime createdAt;

    public static AlbumResponse from(
            AlbumEntity album,
            List<AlbumTrackResponse> tracks
    ) {
        return new AlbumResponse(
                album.getId(),
                album.getMerchantId(),
                album.getName(),
                album.getArtistName(),
                album.getDescription(),
                album.getCoverUrl(),
                tracks,
                album.getStatus(),
                album.getRejectReason(),
                album.getCreatedAt()
        );
    }
}