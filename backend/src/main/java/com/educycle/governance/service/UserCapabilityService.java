package com.educycle.governance.service;

import com.educycle.account.domain.AppUser;
import com.educycle.governance.domain.Sanction;
import com.educycle.infrastructure.common.SanctionQueryPort;

import java.util.List;
import java.util.Set;

/**
 * 统一能力判断（06 §3.1，全模块唯一入口）。
 * 能力 = 账号状态 ∩ 全部生效处罚（status=ACTIVE 且未过期）；
 * 同时实现 SanctionQueryPort 供 catalog / trade 查询生效处罚。
 */
public interface UserCapabilityService extends SanctionQueryPort {

    List<Sanction> findActiveSanctions(long userId);

    Set<String> activeTypeCodes(long userId);

    /** 发布/上架商品、发布求租：VERIFIED ∧ 非 SUSPENDED ∧ 无生效 PUBLISH_BAN。 */
    void requirePublishable(AppUser user);

    /** 创建订单：VERIFIED ∧ 非 SUSPENDED ∧ 无生效 NEW_ORDER_BAN。 */
    void requireCanCreateOrder(AppUser user);

    /** 发送消息：非 SUSPENDED 可发；SUSPENDED 仅可在已有订单会话内发送；DISABLED 全部拒绝。 */
    void requireCanSend(AppUser user, boolean inExistingOrderConversation);

    /** 履行已有订单 / 发起申诉与案件：account_status ≠ DISABLED。 */
    void requireCanPerform(AppUser user);

    /** 提交评价：VERIFIED ∧ 非 SUSPENDED。 */
    void requireEvaluable(AppUser user);

    /**
     * 存在生效 ACCOUNT_SUSPENDED → SUSPENDED；否则 SUSPENDED 恢复 ACTIVE
     * （人工 DISABLED 不恢复；其他限制类型不改变账号状态）。
     */
    void recomputeAccountStatus(long userId);
}
