package com.educycle.account.service;

import com.educycle.account.domain.AppUser;
import com.educycle.account.domain.CampusVerification;
import com.educycle.account.dto.MeResponse;
import com.educycle.account.dto.VerificationMeResponse;
import com.educycle.account.dto.VerificationSubmitRequest;
import com.educycle.account.dto.VerificationSubmitResponse;

/** 校园认证：学生提交 + 后台审核（02 §2.3/§2.4）。 */
public interface VerificationService {

    /** 学生提交认证：每用户一条记录；VERIFIED/PENDING 再提交 CONFLICT；限流 3 次/天。 */
    VerificationSubmitResponse submit(Long userId, VerificationSubmitRequest request);

    /** GET /verifications/me。 */
    VerificationMeResponse me(Long userId);

    /** /me 内嵌的认证视图（status 面向用户，用 AuthStatus 语义：APPROVED→VERIFIED）。 */
    MeResponse.VerificationView meView(AppUser user);

    /** 后台通过：同事务更新记录 + app_user.authStatus + 通知 + 审计。 */
    void approve(Long verificationId, Long adminId);

    /** 后台驳回：reason 必填。 */
    void reject(Long verificationId, String reason, Long adminId);

    /** 将认证记录状态映射为用户可见状态。 */
    static String authStatusOf(CampusVerification.Status status) {
        return VerificationPresentation.authStatusOf(status);
    }

    /** 展示脱敏学号。 */
    static String maskStudentNo(String studentNo) {
        return VerificationPresentation.maskStudentNo(studentNo);
    }
}
