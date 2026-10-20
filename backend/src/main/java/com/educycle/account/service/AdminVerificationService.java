package com.educycle.account.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.domain.CampusVerification;
import com.educycle.account.dto.AdminVerificationDto;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.account.repository.CampusVerificationRepository;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 认证审核列表（02 §2.4，REVIEWER 或 ADMIN）。 */
@Service
public class AdminVerificationService {

    private final CampusVerificationRepository verificationRepository;
    private final AppUserRepository userRepository;

    public AdminVerificationService(CampusVerificationRepository verificationRepository,
                                    AppUserRepository userRepository) {
        this.verificationRepository = verificationRepository;
        this.userRepository = userRepository;
    }

    /** 列表：status 缺省 PENDING；非法取值 400；用户信息一次批量加载。 */
    @Transactional(readOnly = true)
    public Page<AdminVerificationDto.Item> list(String status, Pageable pageable) {
        CampusVerification.Status filter = parseStatus(status);
        Page<CampusVerification> page = verificationRepository.findByStatusPage(filter, pageable);
        List<Long> userIds = page.getContent().stream().map(CampusVerification::getUserId).toList();
        Map<Long, AppUser> users = new HashMap<>();
        if (!userIds.isEmpty()) {
            userRepository.findAllById(userIds).forEach(u -> users.put(u.getId(), u));
        }
        return page.map(v -> {
            AppUser user = users.get(v.getUserId());
            return AdminVerificationDto.Item.of(v,
                    user == null ? null : user.getUsername(),
                    user == null ? null : user.getNickname());
        });
    }

    private CampusVerification.Status parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return CampusVerification.Status.PENDING;
        }
        try {
            return CampusVerification.Status.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "status 取值应为 PENDING/APPROVED/REJECTED");
        }
    }
}
