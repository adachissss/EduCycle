package com.educycle.infrastructure.common;

/**
 * 交易卡片消息写入端口（04 消息模块实现；05 交易模块在同事务内写入卡片消息）。
 * 卡片按实际操作人发送，对方计入未读；读取卡片不代表同意约定。
 */
public interface TradeCardMessagePort {

    /**
     * 在商品会话写入一条 TRADE 卡片消息。
     *
     * @param conversationId 会话 ID（须为 sender 参与的 ITEM 会话）
     * @param senderId       实际操作人
     * @param text           卡片摘要文本（会话列表预览用）
     * @param tradeEventId   关联 order_event.id（幂等：同事件不重复写入）
     */
    void sendCard(long conversationId, long senderId, String text, long tradeEventId);
}
