package com.educycle.infrastructure.common;

/** 站内通知端口：业务模块通过该接口通知用户，消息模块（04）提供真实实现。 */
public interface UserNotifier {

    /**
     * @param userId  接收用户
     * @param type    通知类型（如 VERIFICATION_APPROVED、ORDER_CREATED）
     * @param title   标题
     * @param content 内容
     */
    void notify(long userId, String type, String title, String content);
}
