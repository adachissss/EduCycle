package com.educycle.infrastructure.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 04 消息模块实现前：通知仅记录日志（不落正文，避免敏感内容进日志），不丢失调用语义。 */
public class LogUserNotifier implements UserNotifier {

    private static final Logger log = LoggerFactory.getLogger(LogUserNotifier.class);

    @Override
    public void notify(NotificationEvent event) {
        log.info("[notify] userId={} type={} eventKey={}", event.userId(), event.type(), event.eventKey());
    }
}
