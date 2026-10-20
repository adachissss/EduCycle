package com.educycle.account.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.dto.MePatchRequest;
import com.educycle.account.dto.MeResponse;
import com.educycle.account.repository.AppUserRepository;
import com.educycle.infrastructure.common.ActiveSanction;
import com.educycle.infrastructure.common.SanctionQueryPort;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.infrastructure.file.FileObject;
import com.educycle.infrastructure.file.FileObjectRepository;
import com.educycle.infrastructure.file.FileService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 个人资料（02 §2.2 GET/PATCH /me）。 */
@Service
public class UserService {

    private final AppUserRepository userRepository;
    private final FileObjectRepository fileRepository;
    private final FileService fileService;
    private final VerificationService verificationService;
    private final SanctionQueryPort sanctionQueryPort;

    public UserService(AppUserRepository userRepository, FileObjectRepository fileRepository,
                       FileService fileService, VerificationService verificationService,
                       SanctionQueryPort sanctionQueryPort) {
        this.userRepository = userRepository;
        this.fileRepository = fileRepository;
        this.fileService = fileService;
        this.verificationService = verificationService;
        this.sanctionQueryPort = sanctionQueryPort;
    }

    @Transactional(readOnly = true)
    public MeResponse me(Long userId) {
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        List<ActiveSanction> sanctions = sanctionQueryPort.findActive(user.getId());
        return MeResponse.of(user, verificationService.meView(user), sanctions);
    }

    /** 修改昵称/头像；头像必须是本人上传的 avatar 文件。 */
    @Transactional
    public void patch(Long userId, MePatchRequest request) {
        boolean hasNickname = request.nickname() != null && !request.nickname().isBlank();
        boolean hasAvatar = request.avatarFileId() != null;
        if (!hasNickname && !hasAvatar) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "nickname 与 avatarFileId 至少提供一个");
        }
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "用户不存在"));
        if (hasNickname) {
            user.setNickname(request.nickname().trim());
        }
        if (hasAvatar) {
            FileObject file = fileRepository.findById(request.avatarFileId())
                    .orElseThrow(() -> new BizException(ErrorCode.VALIDATION_ERROR, "头像文件不存在"));
            if (!file.getUploaderId().equals(user.getId())) {
                throw new BizException(ErrorCode.VALIDATION_ERROR, "头像必须是本人上传的文件");
            }
            Long oldAvatar = user.getAvatarFileId();
            user.setAvatarFileId(file.getId());
            if (oldAvatar != null && !oldAvatar.equals(file.getId())) {
                // 原头像若无其他绑定进入待清理
                fileService.releaseIfUnreferenced(oldAvatar);
            }
        }
        userRepository.save(user);
    }
}
