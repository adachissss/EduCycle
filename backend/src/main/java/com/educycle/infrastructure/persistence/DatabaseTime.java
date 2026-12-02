package com.educycle.infrastructure.persistence;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** MySQL DATETIME stores UTC values without a time-zone component. */
public final class DatabaseTime {

    private DatabaseTime() {
    }

    public static Instant fromUtc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
