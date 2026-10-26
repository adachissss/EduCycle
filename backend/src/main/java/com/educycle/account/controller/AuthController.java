package com.educycle.account.controller;

import com.educycle.account.dto.CaptchaRequest;
import com.educycle.account.dto.CaptchaResponse;
import com.educycle.account.dto.LoginRequest;
import com.educycle.account.dto.LoginResponse;
import com.educycle.account.dto.RecoveryApplyRequest;
import com.educycle.account.dto.RegisterRequest;
import com.educycle.account.dto.RegisterResponse;
import com.educycle.account.dto.TokenPairRequest;
import com.educycle.account.dto.TokenPairResponse;
import com.educycle.account.service.AuthService;
import com.educycle.account.service.CaptchaService;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 认证接口（02 §2.1，免登录）。 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterResponse register(@Valid @RequestBody RegisterRequest request, HttpServletRequest httpRequest) {
        return authService.register(request.username(), request.password(), request.nickname(),
                clientIp(httpRequest), request.captchaId(), request.captchaAnswer());
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        return authService.login(request.username(), request.password(), clientIp(httpRequest),
                request.captchaId(), request.captchaAnswer());
    }

    /** 获取图形验证码（08 §8.2，匿名）：scene 为 REGISTER 或 LOGIN，登录场景须带 username。 */
    @PostMapping("/captcha")
    public CaptchaResponse captcha(@Valid @RequestBody CaptchaRequest request) {
        CaptchaService.Scene scene;
        try {
            scene = CaptchaService.Scene.valueOf(request.scene().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "scene 须为 REGISTER 或 LOGIN");
        }
        return authService.fetchCaptcha(scene, request.username());
    }

    @PostMapping("/refresh")
    public TokenPairResponse refresh(@Valid @RequestBody TokenPairRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestBody(required = false) TokenPairRequest request) {
        authService.logout(CurrentUser.require().id(), request == null ? null : request.refreshToken());
    }

    @PostMapping("/recovery/apply")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void applyRecovery(@Valid @RequestBody RecoveryApplyRequest request) {
        authService.applyRecovery(request.credential(), request.newPassword());
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
