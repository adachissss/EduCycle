package com.educycle.infrastructure.common;

/** 头像访问端口（account 模块实现）：用于判定“某人当前头像”文件是否可被登录用户读取。 */
public interface AvatarAccessPort {

    /** 指定用户当前头像文件 ID；无头像返回 null。 */
    Long currentAvatarFileId(long userId);
}
