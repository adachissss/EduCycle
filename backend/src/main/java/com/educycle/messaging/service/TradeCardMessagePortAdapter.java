package com.educycle.messaging.service;

import com.educycle.infrastructure.common.TradeCardMessagePort;
import com.educycle.messaging.domain.ChatMessage;
import com.educycle.messaging.repository.ChatMessageRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 交易卡片消息写入（05 调用，04 实现）：TRADE 消息与交易操作同事务，
 * 按 trade_event_id 幂等（先查后插，唯一索引 uk_msg_trade_event 兜底并发）。
 */
@Service
public class TradeCardMessagePortAdapter implements TradeCardMessagePort {

    private final ChatMessageRepository chatMessageRepository;

    public TradeCardMessagePortAdapter(ChatMessageRepository chatMessageRepository) {
        this.chatMessageRepository = chatMessageRepository;
    }

    @Override
    public void sendCard(long conversationId, long senderId, String text, long tradeEventId) {
        if (chatMessageRepository.findByTradeEventId(tradeEventId).isPresent()) {
            return;
        }
        ChatMessage m = new ChatMessage();
        m.setConversationId(conversationId);
        m.setSenderId(senderId);
        m.setContentType(ChatMessage.ContentType.TRADE);
        m.setText(text);
        m.setTradeEventId(tradeEventId);
        m.setClientMsgId("trade-" + tradeEventId);
        try {
            chatMessageRepository.saveAndFlush(m);
        } catch (DataIntegrityViolationException ex) {
            // 并发同事件：唯一索引兜底，视为已写入
        }
    }
}
