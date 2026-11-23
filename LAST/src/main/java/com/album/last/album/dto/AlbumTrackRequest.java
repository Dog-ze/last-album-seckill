package com.album.last.album.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class AlbumTrackRequest {

    @Min(value = 1, message = "曲序必须从 1 开始")
    private Integer trackNo;

    @NotBlank(message = "曲目名称不能为空")
    @Size(max = 100, message = "曲目名称不能超过 100 个字符")
    private String title;

    @Pattern(
            regexp = "^\\d{1,2}:[0-5]\\d$",
            message = "曲目时长格式应为 mm:ss，例如 03:42"
    )
    private String duration;
}