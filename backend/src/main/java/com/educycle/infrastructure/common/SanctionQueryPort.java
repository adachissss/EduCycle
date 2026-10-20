package com.educycle.infrastructure.common;

import java.util.List;

/** 处罚查询端口（06 治理模块实现；06 前返回空列表，接口契约固定）。 */
public interface SanctionQueryPort {

    List<ActiveSanction> findActive(long userId);
}
