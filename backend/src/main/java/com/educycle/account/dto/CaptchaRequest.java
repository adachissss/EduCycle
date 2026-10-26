package com.educycle.account.dto;

import jakarta.validation.constraints.NotBlank;

/** 验证码获取请求（08 §8.2）：scene 为 REGISTER 或 LOGIN；登录场景须带 username。 */
public record CaptchaRequest(
        @NotBlank String scene,
        String username) {
}
