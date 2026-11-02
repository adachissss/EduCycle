package com.educycle.infrastructure.common;

/**
 * 求租联系记录端口（08 实现；05 在求租沟通会话发起约定时回填商品）。
 * 目的：同一需求同一联系人的回应列表能显示实际成交商品。
 */
public interface DemandContactPort {

    /** 将联系记录的商品更新为实际发起约定的商品；无联系记录时忽略。 */
    void bindItem(long demandId, long contactorId, long itemId);
}
