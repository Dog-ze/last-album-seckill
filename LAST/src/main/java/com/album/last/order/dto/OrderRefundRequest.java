package com.album.last.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class OrderRefundRequest {

    @NotBlank(message = "退款理由不能为空")
    @Size(max = 200, message = "退款理由不能超过 200 个字符")
    private String reason;
}
