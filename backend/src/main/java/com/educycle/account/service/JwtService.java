package com.educycle.account.service;

import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.common.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;

/**
 * JWT 与 refresh 令牌（02 §3）：
 * access HS256，claims sub/username/role；refresh 为 256 位随机不透明串，库中存 SHA-256。
 */
@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    /** application.yml 中的开发默认值：仅允许无 profile（本地）或未带 prod 的 profile 使用。 */
    private static final String DEV_DEFAULT_SECRET = "dev-local-secret-0123456789-0123456789abcdef";

    private final EduCycleProperties props;
    private final SecretKey key;

    public JwtService(EduCycleProperties props, Environment environment) {
        this.props = props;
        String secret = props.getJwt().getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("educycle.jwt.secret 长度必须 ≥ 32 字节");
        }
        if (DEV_DEFAULT_SECRET.equals(secret)) {
            String[] profiles = environment.getActiveProfiles();
            boolean devMode = profiles.length == 0 || Arrays.stream(profiles).noneMatch(p -> p.equals("prod"));
            if (!devMode) {
                throw new IllegalStateException("prod 环境必须配置独立的 educycle.jwt.secret");
            }
            log.warn("使用 JWT 开发默认密钥，仅限本地/开发环境");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /** access token 与过期时间。 */
    public record AccessToken(String token, Instant expiresAt) {
    }

    public AccessToken issueAccess(Long userId, String username, Role role) {
        Instant now = Instant.now();
        Instant exp = now.plus(props.getJwt().getAccessTtl());
        String token = Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("role", role.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(key)
                .compact();
        return new AccessToken(token, exp);
    }

    /** 校验签名与有效期；失败抛 io.jsonwebtoken.JwtException。 */
    public Claims parseAccess(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    /** 生成 256 位随机 refresh 令牌（URL-safe Base64，无填充）。 */
    public String generateRefreshToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
