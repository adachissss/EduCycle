package com.educycle.infrastructure.common;

/** 账号角色（00-overview §5.2）。 */
public enum Role {
    STUDENT,
    REVIEWER,
    ADMIN;

    /** 是否后台角色（REVIEWER/ADMIN）。 */
    public boolean isBackend() {
        return this == REVIEWER || this == ADMIN;
    }
}
