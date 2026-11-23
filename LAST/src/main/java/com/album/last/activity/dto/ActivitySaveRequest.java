package com.album.last.activity.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
public class ActivitySaveRequest {

    @NotNull(message = "专辑不能为空")
    private Long albumId;

    @NotBlank(message = "活动名称不能为空")
    @Size(max = 100, message = "活动名称不能超过100个字符")
    private String name;

    @NotNull(message = "抢购价格不能为空")
    @DecimalMin(value = "0.01", message = "抢购价格必须大于0")
    @jakarta.validation.constraints.Digits(integer = 8, fraction = 2, message = "价格最多8位整数、2位小数")
    private BigDecimal price;

    @NotNull(message = "总库存不能为空")
    @Min(value = 1, message = "总库存至少为1")
    private Integer totalStock;

    @NotNull(message = "每人限购数量不能为空")
    @Min(value = 1, message = "每人限购数量至少为1")
    @Max(value = 1, message = "每人限购数量固定为1")
    private Integer purchaseLimit;

    @NotNull(message = "付款时限不能为空")
    @Min(value = 15, message = "支付时限固定为15分钟")
    @Max(value = 15, message = "支付时限固定为15分钟")
    private Integer paymentTimeoutMinutes;

}
