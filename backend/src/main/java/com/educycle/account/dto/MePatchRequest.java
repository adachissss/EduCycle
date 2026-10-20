package com.educycle.account.dto;

import jakarta.validation.constraints.Size;

/** PATCH /me 请求（至少一个字段，02 §2.2）。 */
public record MePatchRequest(@Size(min = 1, max = 32) String nickname, Long avatarFileId) {
}
