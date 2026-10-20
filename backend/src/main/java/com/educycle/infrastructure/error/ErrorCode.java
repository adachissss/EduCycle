package com.educycle.infrastructure.error;

/** 全局错误码（00-overview §4）；模块特有错误码在本枚举扩展。 */
public enum ErrorCode {
    VALIDATION_ERROR(400),
    UNAUTHENTICATED(401),
    REFRESH_TOKEN_INVALID(401),
    FORBIDDEN(403),
    VERIFICATION_REQUIRED(403),
    SANCTION_BLOCKED(403),
    NOT_FOUND(404),
    CONFLICT(409),
    DUPLICATE_CLIENT_KEY(409),
    USERNAME_TAKEN(409),
    ITEM_OCCUPIED(409),
    ITEM_NOT_AVAILABLE(409),
    ORDER_STATE_CONFLICT(409),
    ORDER_RESPONSE_EXPIRED(409),
    PENDING_ORDER_LIMIT(409),
    QUOTE_CHANGED(409),
    HANDOVER_STAGE_MISMATCH(409),
    HANDOVER_REVISION_CHANGED(409),
    FUND_STATE_CONFLICT(409),
    FUND_SETTLEMENT_IMBALANCED(409),
    APPEAL_WINDOW_CLOSED(409),
    DEMAND_NOT_ACTIVE(409),
    RATE_LIMITED(429),
    AI_TASK_LIMIT(429),
    INTERNAL_ERROR(500);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
