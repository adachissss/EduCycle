package com.educycle.account.dto;

import com.educycle.infrastructure.common.AuthStatus;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

/** 注册响应（02 §2.1）。 */
public record RegisterResponse(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        String username,
        String nickname,
        AuthStatus authStatus) {
}
