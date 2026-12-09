package com.educycle.trade.service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/** 交易模块共用的订单号、业务时区与快照金额读取规则。 */
final class OrderValues {
    private OrderValues() {
    }

    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ORDER_NO_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    static long asLong(Object v, Long fallback) {
        Long parsed = asLongOrNull(v);
        return parsed == null ? (fallback == null ? 0L : fallback) : parsed;
    }

    static Long asLongOrNull(Object v) {
        if (v instanceof Number n) {
            return n.longValue();
        }
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    static String generateOrderNo() {
        return "OD" + ORDER_NO_TS.format(Instant.now().atZone(ZONE))
                + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
    }
}
