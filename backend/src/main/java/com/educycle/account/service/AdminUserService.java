package com.educycle.account.service;

import com.educycle.account.dto.AdminUserDto;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** 后台账号管理（02 §2.4，仅 ADMIN）。 */
public interface AdminUserService {

    /** 创建后台账号（REVIEWER/ADMIN）。 */
    AdminUserDto.ListUser create(AdminUserDto.CreateRequest request, Long adminId);

    Page<AdminUserDto.ListUser> list(String keyword, AuthStatus authStatus, Role role, Pageable pageable);

    /** 详情：用户 + 认证记录 + 统计（商品/订单随 03/05 模块接入后查询）。 */
    AdminUserDto.UserDetail detail(Long userId);

    /** 改角色（仅后台账号，不能操作自己；最后一个 ADMIN 不可降级）。 */
    AdminUserDto.ListUser changeRole(Long userId, Role newRole, Long adminId);

    /** 状态变更：DISABLED 立即吊销全部 refresh 令牌（不能操作自己；最后一个 ADMIN 不可停用）。 */
    AdminUserDto.ListUser changeStatus(Long userId, AccountStatus status, String reason, Long adminId);

    /** 签发一次性重置凭据。 */
    AdminUserDto.RecoveryResponse issueRecovery(Long userId, Long adminId);
}
