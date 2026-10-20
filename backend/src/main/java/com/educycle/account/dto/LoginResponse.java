package com.educycle.account.dto;

import com.educycle.account.domain.AppUser;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 登录响应（02 §2.1）。 */
public record LoginResponse(
        UserView user,
        String accessToken,
        String refreshToken,
        Instant accessExpiresAt) {

    public record UserView(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String username,
            String nickname,
            @JsonSerialize(using = ToStringSerializer.class) Long avatarFileId,
            AuthStatus authStatus,
            Role role) {

        public static UserView of(AppUser user) {
            return new UserView(user.getId(), user.getUsername(), user.getNickname(),
                    user.getAvatarFileId(), user.getAuthStatus(), user.getRole());
        }
    }
}
