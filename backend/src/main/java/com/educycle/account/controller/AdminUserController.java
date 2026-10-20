package com.educycle.account.controller;

import com.educycle.account.dto.AdminUserDto;
import com.educycle.account.service.AdminUserService;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.web.CurrentUser;
import com.educycle.infrastructure.web.PageQuery;
import com.educycle.infrastructure.web.PageResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 后台账号管理（02 §2.4，仅 ADMIN；安全链保证 REVIEWER 及以上进入 /admin/**，此处再校验 ADMIN）。 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final AdminUserService service;

    public AdminUserController(AdminUserService service) {
        this.service = service;
    }

    private CurrentUser requireAdmin() {
        CurrentUser user = CurrentUser.require();
        if (user.role() != Role.ADMIN) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅 ADMIN 可管理后台账号");
        }
        return user;
    }

    @PostMapping
    public AdminUserDto.ListUser create(@Valid @RequestBody AdminUserDto.CreateRequest request) {
        return service.create(request, requireAdmin().id());
    }

    @GetMapping
    public PageResponse<AdminUserDto.ListUser> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) AuthStatus authStatus,
            @RequestParam(required = false) Role role,
            @Valid PageQuery page) {
        requireAdmin();
        Page<AdminUserDto.ListUser> result = service.list(keyword, authStatus, role, page.toPageable());
        return PageResponse.of(result.getContent(), page.getPage(), page.getSize(), result.getTotalElements());
    }

    @GetMapping("/{id}")
    public AdminUserDto.UserDetail detail(@PathVariable Long id) {
        requireAdmin();
        return service.detail(id);
    }

    @PutMapping("/{id}/role")
    public AdminUserDto.ListUser changeRole(@PathVariable Long id,
                                            @Valid @RequestBody AdminUserDto.RoleRequest request) {
        return service.changeRole(id, request.role(), requireAdmin().id());
    }

    @PostMapping("/{id}/status")
    public AdminUserDto.ListUser changeStatus(@PathVariable Long id,
                                              @Valid @RequestBody AdminUserDto.StatusRequest request) {
        return service.changeStatus(id, request.status(), request.reason(), requireAdmin().id());
    }

    @PostMapping("/{id}/recovery")
    public AdminUserDto.RecoveryResponse issueRecovery(@PathVariable Long id) {
        return service.issueRecovery(id, requireAdmin().id());
    }
}
