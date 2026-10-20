package com.educycle.infrastructure.audit;

/** 审计动作常量（各模块登记）。 */
public final class AuditActions {

    /** 敏感文件查看（01 §2.1） */
    public static final String FILE_SENSITIVE_VIEW = "FILE_SENSITIVE_VIEW";
    /** 后台账号管理（02 §2.4） */
    public static final String ADMIN_USER_CREATE = "ADMIN_USER_CREATE";
    public static final String ADMIN_USER_ROLE_CHANGE = "ADMIN_USER_ROLE_CHANGE";
    public static final String ADMIN_USER_STATUS_CHANGE = "ADMIN_USER_STATUS_CHANGE";
    public static final String ADMIN_RECOVERY_ISSUE = "ADMIN_RECOVERY_ISSUE";
    /** 校园认证审核（02 §2.4） */
    public static final String VERIFICATION_APPROVE = "VERIFICATION_APPROVE";
    public static final String VERIFICATION_REJECT = "VERIFICATION_REJECT";
    /** 平台配置（01 §2.2） */
    public static final String NOTICE_PUBLISH = "NOTICE_PUBLISH";

    private AuditActions() {
    }
}
