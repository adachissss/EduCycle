package com.educycle.account.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.domain.CampusVerification;
import com.educycle.account.dto.AdminUserDto;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.account.repository.CampusVerificationRepository;
import com.educycle.infrastructure.audit.AuditActions;
import com.educycle.infrastructure.audit.AuditService;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.ActiveSanction;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.common.SanctionQueryPort;
import com.educycle.infrastructure.config.EduCycleProperties;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.account.repository.RefreshTokenRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

/** 后台账号管理（02 §2.4，仅 ADMIN）。 */
@Service
public class AdminUserService {

    private final PasswordEncoder passwordEncoder;
    private final AppUserRepository userRepository;
    private final CampusVerificationRepository verificationRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuthService authService;
    private final AuditService auditService;
    private final EduCycleProperties props;
    private final SanctionQueryPort sanctionQueryPort;

    public AdminUserService(PasswordEncoder passwordEncoder, AppUserRepository userRepository,
                            CampusVerificationRepository verificationRepository,
                            RefreshTokenRepository refreshTokenRepository,
                            AuthService authService, AuditService auditService,
                            EduCycleProperties props, SanctionQueryPort sanctionQueryPort) {
        this.passwordEncoder = passwordEncoder;
        this.userRepository = userRepository;
        this.verificationRepository = verificationRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.authService = authService;
        this.auditService = auditService;
        this.props = props;
        this.sanctionQueryPort = sanctionQueryPort;
    }

    /** 创建后台账号（REVIEWER/ADMIN）。 */
    @Transactional
    public AdminUserDto.ListUser create(AdminUserDto.CreateRequest request, Long adminId) {
        if (request.role() != Role.REVIEWER && request.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "后台账号角色只能是 REVIEWER 或 ADMIN");
        }
        if (userRepository.existsByUsername(request.username())) {
            throw new BizException(ErrorCode.USERNAME_TAKEN, "用户名已被占用");
        }
        AppUser user = new AppUser();
        user.setUsername(request.username());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setNickname(request.nickname());
        user.setSchool(props.getSchoolName());
        user.setRole(request.role());
        AppUser saved = userRepository.save(user);
        auditService.record(adminId, AuditActions.ADMIN_USER_CREATE, "user", saved.getId(), null,
                Map.of("role", request.role().name()));
        return AdminUserDto.ListUser.of(saved);
    }

    @Transactional(readOnly = true)
    public Page<AdminUserDto.ListUser> list(String keyword, AuthStatus authStatus, Role role, Pageable pageable) {
        return userRepository.searchPage(keyword, authStatus, role, pageable)
                .map(AdminUserDto.ListUser::of);
    }

    /** 详情：用户 + 认证记录 + 统计（商品/订单随 03/05 模块接入后查询）。 */
    @Transactional(readOnly = true)
    public AdminUserDto.UserDetail detail(Long userId) {
        AppUser user = get(userId);
        com.educycle.account.domain.CampusVerification v =
                verificationRepository.findByUserId(userId).orElse(null);
        AdminUserDto.VerificationView verification = v == null
                ? new AdminUserDto.VerificationView("UNVERIFIED", null, null, null, null, null)
                : new AdminUserDto.VerificationView(VerificationService.authStatusOf(v.getStatus()), v.getFullName(),
                VerificationService.maskStudentNo(v.getStudentNo()), v.getReason(),
                v.getSubmittedAt(), v.getReviewedAt());
        Map<String, Object> stats = Map.of("items", 0, "orders", 0);
        return new AdminUserDto.UserDetail(AdminUserDto.ListUser.of(user), verification,
                sanctionQueryPort.findActive(user.getId()), stats);
    }

    /** 改角色（仅后台账号，不能操作自己；最后一个 ADMIN 不可降级）。 */
    @Transactional
    public AdminUserDto.ListUser changeRole(Long userId, Role newRole, Long adminId) {
        if (newRole != Role.REVIEWER && newRole != Role.ADMIN) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "后台账号角色只能是 REVIEWER 或 ADMIN");
        }
        AppUser user = get(userId);
        if (user.getId().equals(adminId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "不能修改自己的角色");
        }
        if (user.getRole() == Role.STUDENT) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "仅后台账号可修改角色");
        }
        if (user.getRole() == Role.ADMIN && newRole != Role.ADMIN && userRepository.countByRole(Role.ADMIN) <= 1) {
            throw new BizException(ErrorCode.CONFLICT, "不能降级最后一个管理员");
        }
        Role oldRole = user.getRole();
        user.setRole(newRole);
        userRepository.save(user);
        auditService.record(adminId, AuditActions.ADMIN_USER_ROLE_CHANGE, "user", userId, null,
                Map.of("from", oldRole.name(), "to", newRole.name()));
        return AdminUserDto.ListUser.of(user);
    }

    /** 状态变更：DISABLED 立即吊销全部 refresh 令牌（不能操作自己；最后一个 ADMIN 不可停用）。 */
    @Transactional
    public AdminUserDto.ListUser changeStatus(Long userId, AccountStatus status, String reason, Long adminId) {
        AppUser user = get(userId);
        if (user.getId().equals(adminId)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "不能修改自己的状态");
        }
        if (user.getRole() == Role.ADMIN && status != AccountStatus.ACTIVE
                && userRepository.countByRole(Role.ADMIN) <= 1) {
            throw new BizException(ErrorCode.CONFLICT, "不能停用最后一个管理员");
        }
        user.setAccountStatus(status);
        userRepository.save(user);
        if (status == AccountStatus.DISABLED) {
            refreshTokenRepository.revokeAll(userId, Instant.now());
        }
        auditService.record(adminId, AuditActions.ADMIN_USER_STATUS_CHANGE, "user", userId, reason,
                Map.of("status", status.name()));
        return AdminUserDto.ListUser.of(user);
    }

    /** 签发一次性重置凭据。 */
    @Transactional
    public AdminUserDto.RecoveryResponse issueRecovery(Long userId, Long adminId) {
        get(userId);
        AdminUserDto.RecoveryResponse response = authService.issueRecovery(userId, adminId);
        auditService.record(adminId, AuditActions.ADMIN_RECOVERY_ISSUE, "user", userId, null, null);
        return response;
    }

    private AppUser get(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
    }

    private long countAdmins() {
        return userRepository.countByRole(Role.ADMIN);
    }
}
