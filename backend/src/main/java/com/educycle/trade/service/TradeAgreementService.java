package com.educycle.trade.service;

import com.educycle.infrastructure.web.PageQuery;
import com.educycle.trade.domain.TradeOrder;
import com.educycle.trade.dto.TradeAgreementDto;

/**
 * 聊天交易约定（05 §3.5）：ITEM 会话任一参与者（物主或买方）均可发起出售/租赁约定，
 * 订单归属恒为物主/买方，initiator_id 记录发起方；发起方提交条款即确认自己那一份，
 * 修改使修订号 +1 并由修改方重新确认、清空对方确认；双方确认同一修订后锁定并占用商品。
 * 待确认约定不占用商品、不生成款项；每会话至多一份待确认约定。
 */
public interface TradeAgreementService {

    /**
     * 发送交易约定：
     * - ITEM 商品会话：任一参与者发起，商品取会话商品，订单物主/买方按会话席位推导；
     * - DEMAND 求租沟通会话：由联系人物主发起，必须在请求中选择自己的在租商品，订单仍归属该物主与求租者。
     */
    TradeAgreementDto.Summary send(long actorId, long conversationId, TradeAgreementDto.SendRequest req);

    /** 修改约定：参与者均可；修订号 +1，清空双方确认，按最新面交时间重算截止。 */
    TradeAgreementDto.Summary edit(long actorId, long conversationId, long agreementId,
                                   TradeAgreementDto.EditRequest req);

    /** 约定记录（参与者）：标准分页 + 当前待双方确认的约定。 */
    TradeAgreementDto.ListResponse list(long me, long conversationId, PageQuery page);

    /** 后台排查（REVIEWER/ADMIN）：会话的约定记录，无参与者校验。 */
    TradeAgreementDto.ListResponse adminList(long conversationId, PageQuery page);

    /** 约定记录（卡片/列表/详情共用）：当前最新条件 + 双方确认进度 + 允许动作。 */
    TradeAgreementDto.Summary toSummary(TradeOrder o, long viewerId);
}
