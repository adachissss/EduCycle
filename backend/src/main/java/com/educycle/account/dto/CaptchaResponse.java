package com.educycle.account.dto;

import java.time.Instant;

/** 验证码获取响应：答案仅保存在服务端，此处只返回图片与有效期。 */
public record CaptchaResponse(String captchaId, String imageDataUrl, Instant expiresAt) {
}
