package com.educycle.infrastructure.common;

import org.springframework.stereotype.Service;

import java.util.List;

/** 06 治理模块实现前的占位实现。 */
@Service
public class EmptySanctionQueryPort implements SanctionQueryPort {

    @Override
    public List<ActiveSanction> findActive(long userId) {
        return List.of();
    }
}
