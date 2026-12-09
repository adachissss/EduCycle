package com.educycle.account.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.educycle.infrastructure.common.AccountStatus;
import com.educycle.infrastructure.common.AuthStatus;
import com.educycle.infrastructure.common.Role;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** 用户（学生 + 后台账号，02 §1）。 */
@Getter
@Setter
@TableName(value = "app_user", autoResultMap = true)
public class AppUser {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String username;

    private String passwordHash;

    private String nickname;

    /** 头像文件 ID（不加外键，service 层校验归属，02 §1 说明） */
    private Long avatarFileId;

    private String school = "default";

    private AuthStatus authStatus = AuthStatus.UNVERIFIED;

    private AccountStatus accountStatus = AccountStatus.ACTIVE;

    private Role role = Role.STUDENT;

    private Boolean isDemo = false;

    private Instant lastLoginAt;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Instant updatedAt;
}
