package com.educycle.messaging.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 系统通知账号（04 §1）：首次写入业务系统消息时按需创建，独立事务避免并发插入失败影响业务事务。
 * 账号不可登录（DISABLED）、不参与交易。
 */
@Service
public class SystemUserService {

    private static final String SYSTEM_USERNAME = "system";

    private final AppUserRepository userRepository;

    public SystemUserService(AppUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AppUser ensure() {
        AppUser existing = userRepository.findByUsername(SYSTEM_USERNAME).orElse(null);
        if (existing != null) {
            return existing;
        }
        AppUser system = new AppUser();
        system.setUsername(SYSTEM_USERNAME);
        system.setPasswordHash("!");
        system.setNickname("系统通知");
        system.setAuthStatus(AuthStatus.VERIFIED);
        system.setAccountStatus(AccountStatus.DISABLED);
        system.setRole(Role.STUDENT);
        system.setIsDemo(true);
        try {
            return userRepository.saveAndFlush(system);
        } catch (DataIntegrityViolationException ex) {
            return userRepository.findByUsername(SYSTEM_USERNAME).orElse(null);
        }
    }
}
