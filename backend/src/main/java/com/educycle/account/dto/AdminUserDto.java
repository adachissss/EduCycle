package com.educycle.account.dto;

import com.educycle.account.domain.AppUser;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;
import java.util.Map;

/** 后台账号管理 DTO（02 §2.4）。 */
public final class AdminUserDto {

    private AdminUserDto() {
    }

    public record ListUser(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String username,
            String nickname,
            AuthStatus authStatus,
            AccountStatus accountStatus,
            Role role,
            Instant createdAt,
            Instant lastLoginAt) {

        public static ListUser of(AppUser u) {
            return new ListUser(u.getId(), u.getUsername(), u.getNickname(), u.getAuthStatus(),
                    u.getAccountStatus(), u.getRole(), u.getCreatedAt(), u.getLastLoginAt());
        }
    }

    public record CreateRequest(
            @jakarta.validation.constraints.NotBlank
            @jakarta.validation.constraints.Pattern(regexp = "[a-zA-Z0-9_]+")
            @jakarta.validation.constraints.Size(min = 3, max = 32) String username,
            @jakarta.validation.constraints.NotBlank
            @jakarta.validation.constraints.Size(min = 8, max = 64) String password,
            @jakarta.validation.constraints.NotBlank
            @jakarta.validation.constraints.Size(min = 1, max = 32) String nickname,
            @jakarta.validation.constraints.NotNull Role role) {
    }

    public record RoleRequest(@jakarta.validation.constraints.NotNull Role role) {
    }

    public record StatusRequest(
            @jakarta.validation.constraints.NotNull AccountStatus status,
            @jakarta.validation.constraints.NotBlank String reason) {
    }

    public record RecoveryResponse(String credential, Instant expiresAt) {
    }

    public record UserDetail(ListUser user, VerificationView verification,
                             java.util.List<com.educycle.infrastructure.common.ActiveSanction> activeSanctions,
                             Map<String, Object> stats) {
    }

    public record VerificationView(String status, String fullName, String studentNoMasked,
                                   String reason, Instant submittedAt, Instant reviewedAt) {
    }
}
