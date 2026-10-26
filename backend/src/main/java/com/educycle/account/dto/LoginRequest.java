package com.educycle.account.dto;

import jakarta.validation.constraints.NotBlank;

/** 登录请求：账号连续失败达阈值后须带验证码字段（08 §8.2）。 */
public record LoginRequest(
        @NotBlank String username,
        @NotBlank String password,
        String captchaId,
        String captchaAnswer) {
}
