package com.educycle.account.dto;

import java.time.Instant;

/** refresh 响应（02 §2.1）。 */
public record TokenPairResponse(String accessToken, String refreshToken, Instant accessExpiresAt) {
}
