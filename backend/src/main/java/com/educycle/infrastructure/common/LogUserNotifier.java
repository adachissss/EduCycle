package com.educycle.infrastructure.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 04 消息模块实现前：通知仅记录日志，不丢失调用语义。 */
@Service
public class LogUserNotifier implements UserNotifier {

    private static final Logger log = LoggerFactory.getLogger(LogUserNotifier.class);

    @Override
    public void notify(long userId, String type, String title, String content) {
        log.info("[notify] userId={} type={} title={} content={}", userId, type, title, content);
    }
}
