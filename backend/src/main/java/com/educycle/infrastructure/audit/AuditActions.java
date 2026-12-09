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
    /** 商品与品类（03 §2.2） */
    public static final String ITEM_SUBMIT = "ITEM_SUBMIT";
    public static final String ITEM_APPROVE = "ITEM_APPROVE";
    public static final String ITEM_REJECT = "ITEM_REJECT";
    public static final String ITEM_TAKE_DOWN = "ITEM_TAKE_DOWN";
    public static final String CATEGORY_CREATE = "CATEGORY_CREATE";
    public static final String CATEGORY_UPDATE = "CATEGORY_UPDATE";
    /** 消息处置（04 §2.2） */
    public static final String MESSAGE_HIDE = "MESSAGE_HIDE";
    public static final String MESSAGE_SHOW = "MESSAGE_SHOW";
    /** 平台配置（01 §2.2） */
    public static final String NOTICE_PUBLISH = "NOTICE_PUBLISH";
    /** 订单管理（05 §3.7） */
    public static final String TRADE_ORDER_ABNORMAL_CLOSE = "TRADE_ORDER_ABNORMAL_CLOSE";
    /** 案件与处罚（06 §2.2） */
    public static final String CASE_CREATE = "CASE_CREATE";
    public static final String CASE_PROCESS = "CASE_PROCESS";
    public static final String SANCTION_ISSUE = "SANCTION_ISSUE";
    public static final String SANCTION_LIFT = "SANCTION_LIFT";
    public static final String APPEAL_SUBMIT = "APPEAL_SUBMIT";
    public static final String APPEAL_REVIEW = "APPEAL_REVIEW";
    /** 服务台账（07 §2） */
    public static final String LEDGER_EXPENSE_RECORD = "LEDGER_EXPENSE_RECORD";
    public static final String LEDGER_EXPORT = "LEDGER_EXPORT";
    /** 求租需求审核（08 §2.2） */
    public static final String DEMAND_SUBMIT = "DEMAND_SUBMIT";
    public static final String DEMAND_APPROVE = "DEMAND_APPROVE";
    public static final String DEMAND_REJECT = "DEMAND_REJECT";
    public static final String DEMAND_CLOSE = "DEMAND_CLOSE";
    /** 评价治理（09 §2.2） */
    public static final String REVIEW_HIDE = "REVIEW_HIDE";
    public static final String REVIEW_SHOW = "REVIEW_SHOW";
    /** 运营统计导出（09 §3） */
    public static final String REPORT_EXPORT = "REPORT_EXPORT";

    private AuditActions() {
    }
}
