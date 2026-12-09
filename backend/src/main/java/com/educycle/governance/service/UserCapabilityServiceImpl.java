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
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** {@link UserCapabilityService} 的 Spring 实现。 */
@Service("userCapabilityService")
public class UserCapabilityServiceImpl implements UserCapabilityService {

    private final SanctionRepository sanctionRepository;
    private final AppUserRepository appUserRepository;

    public UserCapabilityServiceImpl(SanctionRepository sanctionRepository,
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

    @Override
    @Transactional(readOnly = true)
    public List<Sanction> findActiveSanctions(long userId) {
        Instant now = Instant.now();
        return sanctionRepository.findByStatus(SanctionStatus.ACTIVE).stream()
                .filter(s -> s.getUserId().equals(userId))
                .filter(s -> s.isActive(now))
                .toList();
    }

    @Override
    public Set<String> activeTypeCodes(long userId) {
        return findActiveSanctions(userId).stream()
                .map(Sanction::getSanctionType)
                .collect(Collectors.toSet());
    }

    // ---------- 能力判断（06 §3.1 表） ----------

    @Override
    public void requirePublishable(AppUser user) {
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后才能发布");
        }
        requireNotSuspended(user, "暂不能发布");
        if (activeTypeCodes(user.getId()).contains(SanctionCodes.PUBLISH_BAN)) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "你的账号处于发布限制中，暂不能发布");
        }
    }

    @Override
    public void requireCanCreateOrder(AppUser user) {
        if (user.getAuthStatus() != AuthStatus.VERIFIED) {
            throw new BizException(ErrorCode.VERIFICATION_REQUIRED, "需完成校园身份认证后才能下单");
        }
        requireNotSuspended(user, "暂不能创建订单");
        if (activeTypeCodes(user.getId()).contains(SanctionCodes.NEW_ORDER_BAN)) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "你的账号处于新单限制中，暂不能创建订单");
        }
    }

    @Override
    public void requireCanSend(AppUser user, boolean inExistingOrderConversation) {
        if (user.getAccountStatus() == AccountStatus.DISABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用");
        }
        if (user.getAccountStatus() == AccountStatus.SUSPENDED && !inExistingOrderConversation) {
            throw new BizException(ErrorCode.SANCTION_BLOCKED, "账号处于暂停状态，只能在已有订单会话内发送");
        }
    }

    @Override
    public void requireCanPerform(AppUser user) {
        if (user.getAccountStatus() == AccountStatus.DISABLED) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已停用");
        }
    }

    @Override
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

    @Override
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
