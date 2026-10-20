package com.educycle.infrastructure.common;

/** 处罚类型常量（06 §1 sanction_type 约束值）。 */
public final class SanctionCodes {

    /** 禁发布 */
    public static final String PUBLISH_BAN = "PUBLISH_BAN";
    /** 禁新单 */
    public static final String NEW_ORDER_BAN = "NEW_ORDER_BAN";
    /** 商品下架（物主在租/在售商品被违规下架） */
    public static final String ITEM_TAKEDOWN = "ITEM_TAKEDOWN";
    /** 账号暂停 */
    public static final String ACCOUNT_SUSPENDED = "ACCOUNT_SUSPENDED";

    private SanctionCodes() {
    }
}
