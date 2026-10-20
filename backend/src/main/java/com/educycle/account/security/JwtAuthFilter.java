package com.educycle.account.security;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.web.CurrentUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Bearer access token 校验（02 §3）：
 * 校验签名与有效期 → 按主键加载用户（DISABLED 拒绝）→ SecurityContext 保存 userId/role/authStatus。
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final com.educycle.account.service.JwtService jwtService;
    private final AppUserRepository userRepository;

    public JwtAuthFilter(com.educycle.account.service.JwtService jwtService,
                         AppUserRepository userRepository) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            try {
                Claims claims = jwtService.parseAccess(token);
                Long userId = Long.valueOf(claims.getSubject());
                AppUser user = userRepository.findById(userId).orElse(null);
                if (user != null && user.getAccountStatus() != AccountStatus.DISABLED) {
                    CurrentUser current = new CurrentUser(user.getId(), user.getUsername(),
                            user.getRole(), user.getAuthStatus());
                    UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                            current, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (JwtException | NumberFormatException e) {
                // 无效令牌：不写入 SecurityContext，由安全链返回 401
            }
        }
        chain.doFilter(request, response);
    }
}
