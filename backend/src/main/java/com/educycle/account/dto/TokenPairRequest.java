package com.educycle.account.dto;

import jakarta.validation.constraints.NotBlank;

/** refresh / logout 请求。 */
public record TokenPairRequest(@NotBlank String refreshToken) {
}
