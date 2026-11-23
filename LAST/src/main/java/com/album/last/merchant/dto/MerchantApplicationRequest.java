package com.album.last.merchant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * 审核驳回后，商家申请人修改资料重新提交
 */
@Getter
@Setter
public class MerchantApplicationRequest {

    @NotBlank(message = "商家名称不能为空")
    @Size(max = 100, message = "商家名称不能超过 100 个字符")
    private String merchantName;

    @NotBlank(message = "联系人不能为空")
    @Size(max = 50, message = "联系人不能超过 50 个字符")
    private String contactName;

    @NotBlank(message = "联系电话不能为空")
    @Size(max = 30, message = "联系电话不能超过 30 个字符")
    @jakarta.validation.constraints.Pattern(regexp = "[+0-9][0-9 ()-]{5,29}", message = "联系电话格式不正确")
    private String contactPhone;

    @NotBlank(message = "商家简介不能为空")
    @Size(max = 1000, message = "商家简介不能超过 1000 个字符")
    private String description;
}