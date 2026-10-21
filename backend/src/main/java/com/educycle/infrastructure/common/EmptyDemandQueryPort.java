package com.educycle.infrastructure.common;

/** 08 求租模块实现前的占位实现。 */
public class EmptyDemandQueryPort implements DemandQueryPort {

    @Override
    public boolean isOrderableDemand(long demandId, long userId) {
        return false;
    }
}
