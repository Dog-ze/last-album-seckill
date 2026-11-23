package com.album.last.album;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(
        name = "album_track",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_album_track_no",
                columnNames = {"album_id", "track_no"}
        )
)
public class AlbumTrackEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long albumId;

    @Column(nullable = false)
    private Integer trackNo;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(length = 5)
    private String duration;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void beforeCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}