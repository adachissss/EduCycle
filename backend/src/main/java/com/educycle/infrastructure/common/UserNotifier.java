package com.educycle.infrastructure.common;

/** 站内通知端口：业务模块通过该接口通知用户，消息模块（04）提供真实实现。 */
public interface UserNotifier {

    /** 写入一条通知；同一 (userId, eventKey) 已存在时忽略（事件实例去重）。 */
    void notify(NotificationEvent event);
}
