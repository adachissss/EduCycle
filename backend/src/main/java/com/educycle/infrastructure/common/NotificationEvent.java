package com.educycle.infrastructure.common;

/**
 * 站内通知事件（04 §1）：按“用户 + 事件实例”去重，同一事件实例重复扫描不重复通知。
 * eventKey 由写入方生成为“事件类型 + 动作实例标识”（订单动作取 order_event 行 ID，
 * 审核类取“对象 ID + 审核时间戳”），≤ 64 字符。
 */
public record NotificationEvent(
        long userId,
        String type,
        String eventKey,
        String title,
        String content,
        String refType,
        Long refId) {
}
