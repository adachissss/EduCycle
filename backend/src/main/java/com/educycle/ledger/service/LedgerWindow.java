package com.educycle.ledger.service;

import com.educycle.infrastructure.error.BizException;
import com.educycle.infrastructure.error.ErrorCode;

import java.time.Instant;
import java.time.LocalDate;

/** 导出与查询共用的日期窗口（含首不含尾）。 */
record LedgerWindow(Instant from, Instant to) {
    static LedgerWindow of(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "from 与 to（日期）必填");
        }
        if (to.isBefore(from)) {
            throw new BizException(ErrorCode.VALIDATION_ERROR, "to 不能早于 from");
        }
        java.time.ZoneId zone = java.time.ZoneId.of("Asia/Shanghai");
        return new LedgerWindow(from.atStartOfDay(zone).toInstant(),
                to.plusDays(1).atStartOfDay(zone).toInstant());
    }
}
