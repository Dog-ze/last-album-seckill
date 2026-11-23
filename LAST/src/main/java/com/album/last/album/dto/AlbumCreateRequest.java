package com.album.last.album.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class AlbumCreateRequest {

    @NotBlank(message = "专辑名称不能为空")
    @Size(max = 100, message = "专辑名称不能超过 100 个字符")
    private String name;

    @NotBlank(message = "歌手或团体名称不能为空")
    @Size(max = 100, message = "歌手或团体名称不能超过 100 个字符")
    private String artistName;

    @NotBlank(message = "专辑简介不能为空")
    @Size(max = 1000, message = "专辑简介不能超过 1000 个字符")
    private String description;

    @Size(max = 500, message = "封面地址不能超过 500 个字符")
    private String coverUrl;

    @Size(max = 50, message = "一张专辑最多设置 50 首曲目")
    private List<@NotNull(message = "曲目不能为空") @Valid AlbumTrackRequest> tracks = new ArrayList<>();
}
