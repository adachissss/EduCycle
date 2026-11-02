package com.educycle.account.service;

import com.educycle.account.domain.AccountRecovery;
import com.educycle.account.domain.AppUser;
import com.educycle.account.domain.RefreshToken;
import com.educycle.account.dto.CaptchaResponse;
import com.educycle.account.dto.LoginResponse;
import com.educycle.account.dto.RegisterResponse;
import com.educycle.account.dto.TokenPairResponse;
import com.educycle.account.repository.AccountRecoveryRepository;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.account.repository.RefreshTokenRepository;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.ratelimit.RateLimitScenario;
import com.educycle.infrastructure.ratelimit.RateLimiter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** 注册/登录/刷新/登出/重置凭据（02 §2.1）。 */
@Service
public class AuthService {

    private final PasswordEncoder passwordEncoder;
    private final EduCycleProperties props;
    private final AppUserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AccountRecoveryRepository recoveryRepository;
    private final JwtService jwtService;
    private final RateLimiter rateLimiter;
    private final CaptchaService captchaService;

    /** 登录连续失败状态（按账号，08 §8.1）：达到阈值要求验证码，成功登录或窗口过期清除。 */
    private record LoginFailures(int count, Instant lastFailure) {
    }
    private final java.util.Map<String, LoginFailures> loginFailures = new java.util.concurrent.ConcurrentHashMap<>();

    public AuthService(PasswordEncoder passwordEncoder, EduCycleProperties props,
                       AppUserRepository userRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       AccountRecoveryRepository recoveryRepository,
                       JwtService jwtService, RateLimiter rateLimiter,
                       CaptchaService captchaService) {
        this.passwordEncoder = passwordEncoder;
        this.props = props;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.recoveryRepository = recoveryRepository;
        this.jwtService = jwtService;
        this.rateLimiter = rateLimiter;
        this.captchaService = captchaService;
    }

    private boolean captchaEnabled() {
        return props.getCaptcha().isEnabled();
    }

    /** 该账号当前是否要求登录验证码（阈值内连续失败达阈值）。 */
    private boolean loginCaptchaRequired(String username) {
        if (!captchaEnabled() || props.getCaptcha().getLoginFailureThreshold() <= 0) {
            return false;
        }
        LoginFailures f = loginFailures.get(username);
        if (f == null) {
            return false;
        }
        if (Instant.now().isAfter(f.lastFailure().plus(props.getCaptcha().getLoginFailureWindow()))) {
            loginFailures.remove(username);
            return false;
        }
        return f.count() >= props.getCaptcha().getLoginFailureThreshold();
    }

    private void recordLoginFailure(String username) {
        if (!captchaEnabled()) {
            return;
        }
        Instant now = Instant.now();
        LoginFailures prev = loginFailures.get(username);
        int count = (prev != null && now.isBefore(prev.lastFailure().plus(props.getCaptcha().getLoginFailureWindow())))
                ? prev.count() + 1
                : 1;
        loginFailures.put(username, new LoginFailures(count, now));
    }

    private void clearLoginFailures(String username) {
        loginFailures.remove(username);
    }

    /** 获取图形验证码（登录场景绑定用户名）。 */
    public CaptchaResponse fetchCaptcha(CaptchaService.Scene scene, String username) {
        if (scene == CaptchaService.Scene.LOGIN && (username == null || username.isBlank())) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "登录验证码须指定用户名");
        }
        CaptchaService.Generated g = captchaService.generate(scene,
                scene == CaptchaService.Scene.LOGIN ? username : null);
        return new CaptchaResponse(g.captchaId(), g.imageDataUrl(), g.expiresAt());
    }

    /** 注册：不接收 role；重名 USERNAME_TAKEN；限流按“账号+客户端”隔离；验证码开启时必填（08 §8.2）。 */
    @Transactional
    public RegisterResponse register(String username, String password, String nickname, String clientIp,
                                     String captchaId, String captchaAnswer) {
        rateLimiter.check(RateLimitScenario.REGISTER, username + ":" + clientIp);
        if (captchaEnabled()) {
            captchaService.consume(captchaId, captchaAnswer, CaptchaService.Scene.REGISTER, null);
        }
        if (userRepository.existsByUsername(username)) {
            throw new BizException(ErrorCode.USERNAME_TAKEN, "用户名已被占用");
        }
        AppUser user = new AppUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setNickname(nickname);
        user.setSchool(props.getSchoolName());
        user.setRole(Role.STUDENT);
        return new RegisterResponse(userRepository.save(user).getId(), username, nickname, AuthStatus.UNVERIFIED);
    }

    /**
     * 登录：失败统一 UNAUTHENTICATED；DISABLED 提示已停用；限流按“账号+客户端”隔离。
     * 连续失败达阈值后须带验证码（08 §8）；第 3 次失败响应带 details.captchaRequired=true。
     */
    @Transactional
    public LoginResponse login(String username, String password, String clientIp,
                               String captchaId, String captchaAnswer) {
        rateLimiter.check(RateLimitScenario.LOGIN, username + ":" + clientIp);
        if (captchaEnabled() && loginCaptchaRequired(username)) {
            captchaService.consume(captchaId, captchaAnswer, CaptchaService.Scene.LOGIN, username);
        }
        AppUser user = userRepository.findByUsername(username).orElse(null);
        if (user == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            recordLoginFailure(username);
            Map<String, Object> details = loginCaptchaRequired(username)
                    ? Map.of("captchaRequired", true)
                    : null;
            throw new BizException(ErrorCode.UNAUTHENTICATED, "用户名或密码错误", details);
        }
        if (user.getAccountStatus() == AccountStatus.DISABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用");
        }
        clearLoginFailures(username);
        user.setLastLoginAt(Instant.now());
        userRepository.save(user);
        return buildLoginResponse(user);
    }

    /** 多标签页轮换宽限：首次轮换后 60 秒内可刷新，强制撤销的令牌无宽限。 */
    private static final java.time.Duration REFRESH_GRACE = java.time.Duration.ofSeconds(60);

    /**
     * 刷新令牌：首次使用标记 rotatedAt；轮换宽限从首次使用起固定计算。
     * 已强制撤销、过期或超出轮换宽限的令牌再次使用 → 撤销该用户全部 refresh。
     * 重用检测分支先执行 revokeAll 再抛异常：BizException 不触发回滚，保证吊销持久化。
     */
    @Transactional(noRollbackFor = BizException.class)
    public TokenPairResponse refresh(String refreshTokenValue) {
        if (refreshTokenValue == null || refreshTokenValue.isBlank()) {
            throw new BizException(ErrorCode.REFRESH_TOKEN_INVALID, "refresh 令牌无效");
        }
        String hash = JwtService.sha256Hex(refreshTokenValue);
        RefreshToken stored = refreshTokenRepository.lockByTokenHash(hash)
                .orElseThrow(() -> new BizException(ErrorCode.REFRESH_TOKEN_INVALID, "refresh 令牌无效"));
        Instant now = Instant.now();
        boolean expired = !stored.getExpiresAt().isAfter(now);
        boolean revoked = stored.getRevokedAt() != null;
        boolean rotationExpired = stored.getRotatedAt() != null
                && !now.isBefore(stored.getRotatedAt().plus(REFRESH_GRACE));
        if (expired || revoked || rotationExpired) {
            refreshTokenRepository.revokeAll(stored.getUserId(), now);
            throw new BizException(ErrorCode.REFRESH_TOKEN_INVALID, "refresh 令牌已失效，请重新登录");
        }
        AppUser user = userRepository.findById(stored.getUserId())
                .orElseThrow(() -> new BizException(ErrorCode.REFRESH_TOKEN_INVALID, "用户不存在"));
        if (user.getAccountStatus() == AccountStatus.DISABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用");
        }
        if (stored.getRotatedAt() == null) {
            stored.setRotatedAt(now);
            refreshTokenRepository.save(stored);
        }
        return buildTokenPair(user);
    }

    /** 登出：吊销该用户全部 refresh 令牌（登出重放旧令牌时，已轮换的新令牌一并失效）。 */
    @Transactional
    public void logout(long userId, String refreshTokenValue) {
        refreshTokenRepository.revokeAll(userId, Instant.now());
    }

    /** 一次性凭据重置密码（24h 有效、单次使用）：改密码 + 吊销全部 refresh。 */
    @Transactional
    public void applyRecovery(String credential, String newPassword) {
        if (credential == null || credential.isBlank()) {
            throw new BizException(ErrorCode.REFRESH_TOKEN_INVALID, "重置凭据无效");
        }
        AccountRecovery recovery = recoveryRepository.findByCredentialHash(JwtService.sha256Hex(credential))
                .orElseThrow(() -> new BizException(ErrorCode.REFRESH_TOKEN_INVALID, "重置凭据无效"));
        if (recovery.getUsedAt() != null || recovery.getExpiresAt().isBefore(Instant.now())) {
            throw new BizException(ErrorCode.REFRESH_TOKEN_INVALID, "重置凭据无效");
        }
        AppUser user = userRepository.findById(recovery.getUserId())
                .orElseThrow(() -> new BizException(ErrorCode.REFRESH_TOKEN_INVALID, "重置凭据无效"));
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        recovery.setUsedAt(Instant.now());
        recoveryRepository.save(recovery);
        refreshTokenRepository.revokeAll(user.getId(), Instant.now());
    }

    private LoginResponse buildLoginResponse(AppUser user) {
        TokenPairResponse pair = buildTokenPair(user);
        return new LoginResponse(LoginResponse.UserView.of(user), pair.accessToken(), pair.refreshToken(),
                pair.accessExpiresAt());
    }

    private TokenPairResponse buildTokenPair(AppUser user) {
        JwtService.AccessToken access = jwtService.issueAccess(user.getId(), user.getUsername(), user.getRole());
        return new TokenPairResponse(access.token(), issueRefreshToken(user.getId()), access.expiresAt());
    }

    /** 后台签发一次性重置凭据（24 小时有效、单次使用）；凭据本身仅本次响应可见，库中存哈希。 */
    @Transactional
    public com.educycle.account.dto.AdminUserDto.RecoveryResponse issueRecovery(Long userId, Long adminId) {
        String credential = UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
        AccountRecovery recovery = new AccountRecovery();
        recovery.setUserId(userId);
        recovery.setCredentialHash(JwtService.sha256Hex(credential));
        recovery.setExpiresAt(Instant.now().plus(java.time.Duration.ofHours(24)));
        recovery.setCreatedBy(adminId);
        recoveryRepository.save(recovery);
        return new com.educycle.account.dto.AdminUserDto.RecoveryResponse(credential, recovery.getExpiresAt());
    }

    private String issueRefreshToken(Long userId) {
        String token = jwtService.generateRefreshToken();
        RefreshToken stored = new RefreshToken();
        stored.setUserId(userId);
        stored.setTokenHash(JwtService.sha256Hex(token));
        stored.setExpiresAt(Instant.now().plus(props.getJwt().getRefreshTtl()));
        refreshTokenRepository.save(stored);
        return token;
    }
}
