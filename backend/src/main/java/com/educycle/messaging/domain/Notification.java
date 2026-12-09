package com.educycle.messaging.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 站内通知（04 §1）：按“用户 + 事件实例”（event_key）唯一去重，
 * 同一事件实例重复扫描不重复通知；同一事件类型不同发生时刻可多次通知。
 */
@Getter
@Setter
@TableName(value = "notification", autoResultMap = true)
public class Notification {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String eventType;

    private String eventKey;

    /** ORDER/ITEM/FUND/CASE/SANCTION/VERIFICATION/DEMAND，可空 */
    private String refType;

    private Long refId;

    private String title;

    private String body = "";

    private Instant readAt;

    @TableField(fill = FieldFill.INSERT, updateStrategy = FieldStrategy.NEVER)
    private Instant createdAt;
}
