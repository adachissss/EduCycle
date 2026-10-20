package com.educycle.governance.domain;

/** 案件类型（06 §1）。 */
public enum CaseKind {
    /** 内容举报（对象为商品/消息/用户/求租） */
    CONTENT_REPORT,
    /** 履约纠纷（必须关联订单） */
    DISPUTE
}
