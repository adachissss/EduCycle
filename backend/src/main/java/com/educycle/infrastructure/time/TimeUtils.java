package com.educycle.infrastructure.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** 时间工具（01 §3）：存储一律 UTC，计费日期按 Asia/Shanghai。 */
public final class TimeUtils {

    public static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private TimeUtils() {
    }

    public static Instant nowUtc() {
        return Instant.now();
    }

    /** 计费日期（上海时区当日）。 */
    public static LocalDate todayShanghai() {
        return LocalDate.now(SHANGHAI);
    }

    public static LocalDate plusDays(LocalDate date, long days) {
        return date.plusDays(days);
    }
}
