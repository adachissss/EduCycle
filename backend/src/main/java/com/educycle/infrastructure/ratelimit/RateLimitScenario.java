package com.educycle.infrastructure.ratelimit;

import com.educycle.infrastructure.config.EduCycleProperties;

/** 限流场景（00-overview §5.3）。 */
public enum RateLimitScenario {
    LOGIN("user+client", "默认 0 不限；正值按账号+客户端隔离"),
    REGISTER("user+client", "默认 0 不限；正值按账号+客户端隔离"),
    VERIFICATION_SUBMIT("user", "默认 0 不限"),
    MESSAGE_SEND("user", "300 条/分钟"),
    ORDER_CREATE("user", "默认 0 不限"),
    CASE_CREATE("user", "默认 0 不限"),
    DEMAND_CREATE("user", "默认 0 不限"),
    TICKET_CREATE("user", "5 次/小时"),
    TICKET_REPLY("user", "30 次/小时"),
    AI_TASK("user+flow", "默认 0 不限");

    private final String keyDim;
    private final String desc;

    RateLimitScenario(String keyDim, String desc) {
        this.keyDim = keyDim;
        this.desc = desc;
    }

    public String keyDim() {
        return keyDim;
    }

    public String desc() {
        return desc;
    }

    int capacity(EduCycleProperties props) {
        return switch (this) {
            case LOGIN -> props.getRateLimit().getLoginPerMinute();
            case REGISTER -> props.getRateLimit().getRegisterPerHour();
            case VERIFICATION_SUBMIT -> props.getRateLimit().getVerificationPerDay();
            case MESSAGE_SEND -> props.getRateLimit().getMessagePerMinute();
            case ORDER_CREATE -> props.getRateLimit().getOrderPerHour();
            case CASE_CREATE -> props.getRateLimit().getCasePerDay();
            case DEMAND_CREATE -> props.getRateLimit().getDemandPerDay();
            case AI_TASK -> props.getRateLimit().getAiPerDay();
            case TICKET_CREATE -> 5;
            case TICKET_REPLY -> 30;
        };
    }

    long windowMillis() {
        return switch (this) {
            case LOGIN, MESSAGE_SEND -> 60_000L;
            case REGISTER, ORDER_CREATE, TICKET_CREATE, TICKET_REPLY -> 3_600_000L;
            case VERIFICATION_SUBMIT, AI_TASK, CASE_CREATE, DEMAND_CREATE -> 86_400_000L;
        };
    }
}
