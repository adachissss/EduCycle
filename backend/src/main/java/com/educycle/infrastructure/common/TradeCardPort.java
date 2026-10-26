package com.educycle.infrastructure.common;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 交易卡片视图端口（05 交易模块实现；消息模块读取 TRADE 卡片时富化展示）。
 * 卡片按关联的 order_event 返回订单当前最新内容，而非事件发生时快照。
 */
public interface TradeCardPort {

    /** 按 trade_event_id 取卡片视图；事件或订单不存在返回 empty（前端回退文本展示）。 */
    Optional<TradeCardView> view(long tradeEventId, long viewerId);

    record TradeCardView(
            String eventType,
            Long orderId,
            /** 关联的交接单/变更单 ID（HANDOVER/CHANGE 类事件），其余为 null。 */
            Long targetId,
            /** 卡片摘要（与消息文本一致，供会话列表预览）。 */
            String summary,
            String orderType,
            String stage,
            String itemTitle,
            AgreementView agreement,
            HandoverView handover,
            List<String> allowedActions) {
    }

    /** 约定当前最新条件与双方确认进度。 */
    record AgreementView(
            Long listPriceCents,
            Long finalPriceCents,
            Long baseRentCents,
            Long depositCents,
            Integer rentDays,
            String startDate,
            String returnDueDate,
            String meetingPlace,
            Instant meetingTime,
            String returnMeetingPlace,
            Instant returnMeetingTime,
            String agreementNote,
            Long dueAtHandoverCents,
            Long dueAtReturnCents,
            Instant responseDeadlineAt,
            int revision,
            Instant ownerConfirmedAt,
            Instant buyerConfirmedAt,
            boolean locked) {
    }

    /** 关联交接单当前状态（含线下款项处理声明）。 */
    record HandoverView(
            Long id,
            String kind,
            int revision,
            String status,
            String submittedBy,
            String itemState,
            Map<String, Object> settlementSummary) {
    }
}
