package com.educycle.account.service;

import com.educycle.account.dto.AdminUserDto;
import com.educycle.account.dto.CaptchaResponse;
import com.educycle.account.dto.LoginResponse;
import com.educycle.account.dto.RegisterResponse;
import com.educycle.account.dto.TokenPairResponse;

/** 注册/登录/刷新/登出/重置凭据（02 §2.1）。 */
public interface AuthService {

    /** 获取图形验证码（登录场景绑定用户名）。 */
    CaptchaResponse fetchCaptcha(CaptchaService.Scene scene, String username);

    /** 注册：不接收 role；重名 USERNAME_TAKEN；限流按“账号+客户端”隔离；验证码开启时必填（08 §8.2）。 */
    RegisterResponse register(String username, String password, String nickname, String clientIp,
                              String captchaId, String captchaAnswer);

    /**
     * 登录：失败统一 UNAUTHENTICATED；DISABLED 提示已停用；限流按“账号+客户端”隔离。
     * 连续失败达阈值后须带验证码（08 §8）；第 3 次失败响应带 details.captchaRequired=true。
     */
    LoginResponse login(String username, String password, String clientIp,
                        String captchaId, String captchaAnswer);

    /**
     * 刷新令牌：首次使用标记 rotatedAt；轮换宽限从首次使用起固定计算。
     * 已强制撤销、过期或超出轮换宽限的令牌再次使用 → 撤销该用户全部 refresh。
     * 重用检测分支先执行 revokeAll 再抛异常：BizException 不触发回滚，保证吊销持久化。
     */
    TokenPairResponse refresh(String refreshTokenValue);

    /** 登出：吊销该用户全部 refresh 令牌（登出重放旧令牌时，已轮换的新令牌一并失效）。 */
    void logout(long userId, String refreshTokenValue);

    /** 一次性凭据重置密码（24h 有效、单次使用）：改密码 + 吊销全部 refresh。 */
    void applyRecovery(String credential, String newPassword);

    /** 后台签发一次性重置凭据（24 小时有效、单次使用）；凭据本身仅本次响应可见，库中存哈希。 */
    AdminUserDto.RecoveryResponse issueRecovery(Long userId, Long adminId);
}
