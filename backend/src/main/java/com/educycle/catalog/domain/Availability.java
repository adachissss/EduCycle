package com.educycle.catalog.domain;

/**
 * 商品可交易状态（03 §1）。
 * OCCUPIED/RENTING_OUT/SOLD 的流转由 trade（05）在事务中更新，本模块只读展示；
 * AVAILABLE ↔ OFF_SHELF 由物主/管理员上下架动作驱动。
 */
public enum Availability {
    /** 可用 */
    AVAILABLE,
    /** 已占用（存在有效订单，含等待物主响应） */
    OCCUPIED,
    /** 租出中 */
    RENTING_OUT,
    /** 已售出 */
    SOLD,
    /** 已下架（物主主动、待清洁/维修、违规下架） */
    OFF_SHELF
}
