package com.educycle.account.service;

import com.educycle.account.domain.CampusVerification;

/** 认证状态展示和学号脱敏，不依赖数据库或事务。 */
final class VerificationPresentation {

    private VerificationPresentation() {
    }

    /** 认证记录状态 → 用户认证状态（02 §2.3：面向用户一律 AuthStatus 语义）。 */
    static String authStatusOf(CampusVerification.Status status) {
        return switch (status) {
            case PENDING -> "PENDING";
            case APPROVED -> "VERIFIED";
            case REJECTED -> "REJECTED";
        };
    }

    /** 学号脱敏：保留前 4 位与后 2 位，中间以 * 代替；短号保留首尾、过短全遮掩（02 §2.3）。 */
    static String maskStudentNo(String studentNo) {
        if (studentNo == null) {
            return null;
        }
        int n = studentNo.length();
        if (n <= 2) {
            return "*".repeat(n);
        }
        if (n <= 6) {
            return studentNo.charAt(0) + "*".repeat(n - 2) + studentNo.charAt(n - 1);
        }
        return studentNo.substring(0, 4) + "*".repeat(n - 6) + studentNo.substring(n - 2);
    }
}
