package com.album.last.merchant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * 商家 PC 申请入驻时使用
 */
@Getter
@Setter
public class MerchantOnboardingRequest {

    @NotBlank(message = "商家登录账号不能为空")
    @Size(min = 3, max = 50, message = "账号长度必须在 3 到 50 个字符之间")
    private String username;

    @NotBlank(message = "商家登录密码不能为空")
    @Size(min = 6, max = 50, message = "密码长度必须在 6 到 50 个字符之间")
    private String password;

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