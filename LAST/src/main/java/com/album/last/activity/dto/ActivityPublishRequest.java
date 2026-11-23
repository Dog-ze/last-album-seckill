package com.album.last.activity.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import java.time.LocalDateTime;

@Getter
@Setter
public class ActivityPublishRequest {
    @NotNull(message = "开售时间不能为空")
    private LocalDateTime saleStartTime;

    @NotNull(message = "结束时间不能为空")
    private LocalDateTime saleEndTime;
}
