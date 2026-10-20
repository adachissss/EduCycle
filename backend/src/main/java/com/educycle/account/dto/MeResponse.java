package com.educycle.account.dto;

import com.educycle.account.domain.AppUser;
import com.educycle.infrastructure.common.ActiveSanction;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.List;

/** GET /me 响应（02 §2.2）。 */
public record MeResponse(
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        String username,
        String nickname,
        @JsonSerialize(using = ToStringSerializer.class) Long avatarFileId,
        AuthStatus authStatus,
        AccountStatus accountStatus,
        Role role,
        VerificationView verification,
        List<ActiveSanction> activeSanctions) {

    public record VerificationView(String status, String reason, Instant submittedAt, Instant reviewedAt) {
    }

    public static MeResponse of(AppUser user, VerificationView verification, List<ActiveSanction> sanctions) {
        return new MeResponse(user.getId(), user.getUsername(), user.getNickname(), user.getAvatarFileId(),
                user.getAuthStatus(), user.getAccountStatus(), user.getRole(), verification, sanctions);
    }
}
