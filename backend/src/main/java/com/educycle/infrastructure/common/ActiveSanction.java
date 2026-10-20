package com.educycle.infrastructure.common;

import java.time.Instant;

/** 生效处罚摘要（/me 展示；治理模块 06 提供数据）。 */
public record ActiveSanction(String code, String level, Instant startedAt, Instant expiresAt, String summary) {
}
