package com.educycle.account.security;

import com.educycle.account.repository.CampusVerificationRepository;
import com.educycle.infrastructure.file.FileAccessRule;
import org.springframework.stereotype.Component;

/** 认证材料文件读权限：记录所属用户本人可读（02 §4：他人猜文件 ID 不可读）。 */
@Component
public class VerificationFileRule implements FileAccessRule {

    public static final String BUSINESS_TYPE = "verification_proof";

    private final CampusVerificationRepository verificationRepository;

    public VerificationFileRule(CampusVerificationRepository verificationRepository) {
        this.verificationRepository = verificationRepository;
    }

    @Override
    public String businessType() {
        return BUSINESS_TYPE;
    }

    @Override
    public boolean canRead(long fileId, long userId) {
        return verificationRepository.existsByProofFileIdAndUserId(fileId, userId);
    }
}
