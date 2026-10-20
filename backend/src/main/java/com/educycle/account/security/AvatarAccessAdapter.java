package com.educycle.account.security;

import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.common.AvatarAccessPort;
import org.springframework.stereotype.Component;

/** 头像访问端口实现（account → infrastructure 端口）。 */
@Component
public class AvatarAccessAdapter implements AvatarAccessPort {

    private final AppUserRepository userRepository;

    public AvatarAccessAdapter(AppUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public Long currentAvatarFileId(long userId) {
        return userRepository.findById(userId).map(u -> u.getAvatarFileId()).orElse(null);
    }
}
