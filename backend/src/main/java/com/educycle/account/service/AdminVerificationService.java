package com.educycle.account.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.domain.CampusVerification;
import com.educycle.account.dto.AdminVerificationDto;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.account.repository.CampusVerificationRepository;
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

    @Transactional(readOnly = true)
    public Page<AdminVerificationDto.Item> listPending(Pageable pageable) {
        return verificationRepository
                .findByStatusPage(CampusVerification.Status.PENDING, pageable)
                .map(this::toItem);
    }

    private AdminVerificationDto.Item toItem(CampusVerification v) {
        Map<Long, AppUser> users = userRepository.findAllById(List.of(v.getUserId())).stream()
                .collect(java.util.stream.Collectors.toMap(AppUser::getId, u -> u));
        AppUser user = users.get(v.getUserId());
        return AdminVerificationDto.Item.of(v,
                user == null ? null : user.getUsername(),
                user == null ? null : user.getNickname());
    }
}
