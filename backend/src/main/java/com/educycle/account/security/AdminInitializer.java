package com.educycle.account.security;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.config.EduCycleProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * 初始管理员（02 §1）：读取环境变量 EDUCYCLE_ADMIN_INITIAL_PASSWORD，
 * 用户 admin 不存在则创建（幂等）；环境变量未设置时跳过并记录告警。
 */
@Component
public class AdminInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminInitializer.class);
    private static final String USERNAME = "admin";

    private final AppUserRepository userRepository;
    private final EduCycleProperties props;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    private final String initialPassword;

    public AdminInitializer(AppUserRepository userRepository, EduCycleProperties props,
                            org.springframework.core.env.Environment environment,
                            org.springframework.security.crypto.password.PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.props = props;
        this.passwordEncoder = passwordEncoder;
        this.initialPassword = environment.getProperty("EDUCYCLE_ADMIN_INITIAL_PASSWORD");
    }

    @Override
    public void run(String... args) {
        if (initialPassword == null || initialPassword.isBlank()) {
            log.warn("EDUCYCLE_ADMIN_INITIAL_PASSWORD 未设置，跳过初始管理员创建");
            return;
        }
        if (userRepository.existsByUsername(USERNAME)) {
            return;
        }
        AppUser admin = new AppUser();
        admin.setUsername(USERNAME);
        admin.setPasswordHash(passwordEncoder.encode(initialPassword));
        admin.setNickname("平台管理员");
        admin.setSchool(props.getSchoolName());
        admin.setRole(Role.ADMIN);
        admin.setAuthStatus(AuthStatus.VERIFIED);
        userRepository.save(admin);
        log.info("初始管理员账号已创建：{}", USERNAME);
    }
}
