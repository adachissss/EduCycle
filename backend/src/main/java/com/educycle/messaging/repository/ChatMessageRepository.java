package com.educycle.messaging.repository;

import com.educycle.messaging.domain.ChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    /** 幂等键查询（04 §2.1 发送消息）。 */
    Optional<ChatMessage> findByConversationIdAndClientMsgId(Long conversationId, String clientMsgId);

    /** 交易卡片幂等：同一 order_event 仅一条卡片（uk_msg_trade_event）。 */
    Optional<ChatMessage> findByTradeEventId(Long tradeEventId);

    /** 历史翻页：取 beforeId 更早的消息，ID 倒序（04 §2.1）。 */
    @Query("select m from ChatMessage m where m.conversationId = :cid and m.id < :beforeId " +
            "order by m.id desc")
    List<ChatMessage> findOlder(@Param("cid") Long conversationId, @Param("beforeId") Long beforeId,
                                Pageable pageable);

    /** 拉新：取 afterId 更新的消息，ID 正序（04 §2.1 补读机制）。 */
    @Query("select m from ChatMessage m where m.conversationId = :cid and m.id > :afterId " +
            "order by m.id asc")
    List<ChatMessage> findNewer(@Param("cid") Long conversationId, @Param("afterId") Long afterId,
                                Pageable pageable);

    /** 默认：最新 limit 条（ID 倒序，Java 侧反转为正序）。 */
    @Query("select m from ChatMessage m where m.conversationId = :cid order by m.id desc")
    List<ChatMessage> findLatest(@Param("cid") Long conversationId, Pageable pageable);

    /** 是否还有更早消息（hasMoreOlder）。 */
    @Query("select count(m) > 0 from ChatMessage m where m.conversationId = :cid and m.id < :id")
    boolean existsOlderThan(@Param("cid") Long conversationId, @Param("id") Long id);

    /** 图片消息读权限：fileId → 消息（ChatImageFileRule 用，需校验 HIDDEN 状态）。 */
    Optional<ChatMessage> findByFileId(Long fileId);
}
