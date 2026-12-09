package com.educycle.account.service;

import com.educycle.account.dto.AdminVerificationDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 认证审核列表（02 §2.4，REVIEWER 或 ADMIN）。 */
public interface AdminVerificationService {

    /** 列表：status 缺省 PENDING；非法取值 400；用户信息一次批量加载。 */
    Page<AdminVerificationDto.Item> list(String status, Pageable pageable);
}
