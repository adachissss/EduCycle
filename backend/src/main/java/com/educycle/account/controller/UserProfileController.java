package com.educycle.account.controller;

import com.educycle.account.domain.AppUser;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.time.Instant;

/** 用户公开资料（10 §2）：公开主页/评价页头部展示昵称、头像、认证与加入时间。 */
@RestController
@RequestMapping("/api/v1/users")
public class UserProfileController {

    private final AppUserRepository userRepository;

    public UserProfileController(AppUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/{id}")
    public ProfileResponse profile(@PathVariable("id") long id) {
        AppUser user = userRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        return new ProfileResponse(user.getId(), user.getNickname(), user.getAvatarFileId(),
                user.getAuthStatus() == AuthStatus.VERIFIED, user.getCreatedAt());
    }

    public record ProfileResponse(
            @JsonSerialize(using = ToStringSerializer.class) Long id,
            String nickname,
            @JsonSerialize(using = ToStringSerializer.class) Long avatarFileId,
            boolean verified,
            Instant createdAt) {
    }
}
