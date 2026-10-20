package com.educycle.infrastructure.web;

import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** 当前登录用户（由 JwtAuthFilter 写入 SecurityContext）。 */
public record CurrentUser(Long id, String username, Role role, AuthStatus authStatus) {

    public boolean isBackend() {
        return role == Role.ADMIN || role == Role.REVIEWER;
    }

    /** 取当前用户；未登录抛 UNAUTHENTICATED。 */
    public static CurrentUser require() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CurrentUser user) {
            return user;
        }
        throw new BizException(ErrorCode.UNAUTHENTICATED, "未登录或令牌无效");
    }
}
