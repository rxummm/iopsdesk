package com.iopsdesk.module.access.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 授权项：唯一授权真源。
 * UNIQUE (SUBJECT_TYPE, SUBJECT_ID, MENU_KEY) 保证一个主体对一个菜单只有一条记录，
 * 改主意是 UPDATE CAP，不是再插一条，因此不存在 ALLOW / DENY 并存的歧义。
 */
@Data
@TableName("ACCESS_GRANT")
public class AccessGrant {

    @TableId(value = "ID", type = IdType.AUTO)
    private Long id;

    /** USER | GROUP | EVERYONE */
    @TableField("SUBJECT_TYPE")
    private String subjectType;

    /** 用户名 / 组名 / '*' */
    @TableField("SUBJECT_ID")
    private String subjectId;

    /** 菜单键，'*' 表示全部菜单（仅 USER + SOURCE=ADMIN） */
    @TableField("MENU_KEY")
    private String menuKey;

    /** USE(2) | VIEW(1) | NONE(0) */
    @TableField("CAP")
    private String cap;

    /** BASELINE | SELF | ADMIN */
    @TableField("SOURCE")
    private String source;

    /** ACTIVE | REVOKED | EXPIRED */
    @TableField("STATUS")
    private String status;

    @TableField("REASON")
    private String reason;

    @TableField("REQUESTED_BY")
    private String requestedBy;

    @TableField("APPROVED_BY")
    private String approvedBy;

    @TableField("EFFECTIVE_FROM")
    private LocalDateTime effectiveFrom;

    @TableField("EXPIRE_AT")
    private LocalDateTime expireAt;

    @TableField("CREATE_TIME")
    private LocalDateTime createTime;

    @TableField("UPDATE_TIME")
    private LocalDateTime updateTime;
}
