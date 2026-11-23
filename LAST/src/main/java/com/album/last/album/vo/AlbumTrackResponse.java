package com.album.last.album.vo;

import com.album.last.album.AlbumTrackEntity;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class AlbumTrackResponse {

    private Integer trackNo;

    private String title;

    private String duration;

    public static AlbumTrackResponse from(AlbumTrackEntity track) {
        return new AlbumTrackResponse(
                track.getTrackNo(),
                track.getTitle(),
                track.getDuration()
        );
    }
}