package com.educycle.messaging.service;

import com.educycle.infrastructure.common.NotificationEvent;
import com.educycle.infrastructure.common.UserNotifier;
import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;
import com.educycle.messaging.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 站内通知真实实现（04 §1）：按 (user_id, event_key) 唯一去重，
 * 同一事件实例重复扫描/重复通知不重复入库；与业务事务同提交。
 */
@Service
public class DbUserNotifier implements UserNotifier {

    private static final Logger log = LoggerFactory.getLogger(DbUserNotifier.class);

    private final NotificationRepository repository;

    public DbUserNotifier(NotificationRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public void notify(NotificationEvent event) {
        if (event == null || event.eventKey() == null || event.eventKey().isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "通知事件 eventKey 不能为空");
        }
        if (event.eventKey().length() > 64) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "通知事件 eventKey 过长（≤ 64 字符）");
        }
        repository.insertIgnore(event.userId(), event.type(), event.eventKey(),
                event.refType(), event.refId(), event.title(), event.content());
        log.debug("notification user={} type={} eventKey={}", event.userId(), event.type(), event.eventKey());
    }
}
