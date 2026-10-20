package com.educycle.governance.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.governance.domain.Sanction;
import com.educycle.governance.repository.SanctionRepository;
import com.educycle.governance.domain.SanctionStatus;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.ActiveSanction;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.SanctionCodes;
import com.educycle.infrastructure.common.SanctionQueryPort;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 统一能力判断（06 §3.1，全模块唯一入口）。
 * 能力 = 账号状态 ∩ 全部生效处罚（status=ACTIVE 且未过期）；
 * 同时实现 SanctionQueryPort 供 catalog / trade 查询生效处罚。
 */
@Service
public class UserCapabilityService implements SanctionQueryPort {

    private final SanctionRepository sanctionRepository;
    private final AppUserRepository appUserRepository;

    public UserCapabilityService(SanctionRepository sanctionRepository,
                                 AppUserRepository appUserRepository) {
        this.sanctionRepository = sanctionRepository;
        this.appUserRepository = appUserRepository;
    }

    // ---------- 处罚查询 ----------

    /** 生效处罚摘要（06 前该端口由占位实现返回空）。 */
    @Override
    @Transactional(readOnly = true)
    public List<ActiveSanction> findActive(long userId) {
        Instant now = Instant.now();
        return sanctionRepository.findByStatus(SanctionStatus.ACTIVE).stream()
                .filter(s -> s.getUserId().equals(userId))
                .filter(s -> s.isActive(now))
                .map(s -> new ActiveSanction(s.getSanctionType(), s.getLevel().name(),
                        s.getEffectiveAt(), s.getExpiresAt(), s.getReason()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Sanction> findActiveSanctions(long userId) {
        Instant now = Instant.now();
        return sanctionRepository.findByStatus(SanctionStatus.ACTIVE).stream()
                .filter(s -> s.getUserId().equals(userId))
                .filter(s -> s.isActive(now))
                .toList();
    }

    public Set<String> activeTypeCodes(long userId) {
        return findActiveSanctions(userId).stream()
                .map(Sanction::getSanctionType)
                .collect(Collectors.toSet());
    }

    // ---------- 能力判断（06 §3.1 表） ----------

    /** 发布/上架商品、发布求租：VERIFIED ∧ 非 SUSPENDED ∧ 无生效 PUBLISH_BAN。 */
    public void requirePublishable(AppUser user) {
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后才能发布");
        }
        requireNotSuspended(user, "暂不能发布");
        if (activeTypeCodes(user.getId()).contains(SanctionCodes.PUBLISH_BAN)) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "你的账号处于发布限制中，暂不能发布");
        }
    }

    /** 创建订单：VERIFIED ∧ 非 SUSPENDED ∧ 无生效 NEW_ORDER_BAN。 */
    public void requireCanCreateOrder(AppUser user) {
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后才能下单");
        }
        requireNotSuspended(user, "暂不能创建订单");
        if (activeTypeCodes(user.getId()).contains(SanctionCodes.NEW_ORDER_BAN)) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "你的账号处于新单限制中，暂不能创建订单");
        }
    }

    /** 发送消息：非 SUSPENDED 可发；SUSPENDED 仅可在已有订单会话内发送；DISABLED 全部拒绝。 */
    public void requireCanSend(AppUser user, boolean inExistingOrderConversation) {
        if (user.getAccountStatus() == AccountStatus.DISABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用");
        }
        if (user.getAccountStatus() == AccountStatus.SUSPENDED && !inExistingOrderConversation) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "账号处于暂停状态，只能在已有订单会话内发送");
        }
    }

    /** 履行已有订单 / 发起申诉与案件：account_status ≠ DISABLED。 */
    public void requireCanPerform(AppUser user) {
        if (user.getAccountStatus() == AccountStatus.DISABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用");
        }
    }

    /** 提交评价：VERIFIED ∧ 非 SUSPENDED。 */
    public void requireEvaluable(AppUser user) {
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后才能评价");
        }
        requireNotSuspended(user, "暂不能提交评价");
    }

    private void requireNotSuspended(AppUser user, String message) {
        if (user.getAccountStatus() == AccountStatus.SUSPENDED) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "账号处于暂停状态，" + message);
        }
    }

    // ---------- 账号状态推导（06 §3.1） ----------

    /**
     * 存在生效 ACCOUNT_SUSPENDED → SUSPENDED；否则 SUSPENDED 恢复 ACTIVE
     * （人工 DISABLED 不恢复；其他限制类型不改变账号状态）。
     */
    @Transactional
    public void recomputeAccountStatus(long userId) {
        AppUser user = appUserRepository.findById(userId).orElse(null);
        if (user == null) {
            return;
        }
        boolean suspended = activeTypeCodes(userId).contains(SanctionCodes.ACCOUNT_SUSPENDED);
        if (suspended && user.getAccountStatus() == AccountStatus.ACTIVE) {
            user.setAccountStatus(AccountStatus.SUSPENDED);
            appUserRepository.save(user);
        } else if (!suspended && user.getAccountStatus() == AccountStatus.SUSPENDED) {
            user.setAccountStatus(AccountStatus.ACTIVE);
            appUserRepository.save(user);
        }
    }
}
