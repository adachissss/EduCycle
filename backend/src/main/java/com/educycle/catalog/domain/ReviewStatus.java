package com.educycle.catalog.domain;

/** 商品审核状态（03 §1，与 availability 分离存储）。 */
public enum ReviewStatus {
    /** 草稿（submit=false 保存） */
    DRAFT,
    /** 待审 */
    PENDING,
    /** 通过 */
    APPROVED,
    /** 驳回 */
    REJECTED
}
