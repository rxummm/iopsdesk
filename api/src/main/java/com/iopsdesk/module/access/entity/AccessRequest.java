package com.iopsdesk.module.access.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 申请单。唯一约束只作用于 PENDING_KEY（仅 PENDING 有值），
 * 同一人同一菜单只能有一个待处理申请，但 APPROVED/REJECTED/CANCELLED 历史可保留多条。
 * PENDING_KEY 由应用维护（C19 起不再是 MySQL 生成列），以便 Db2 for i 兼容。
 */
@Data
@TableName("ACCESS_REQUEST")
public class AccessRequest {

    @TableId(value = "ID", type = IdType.AUTO)
    private Long id;

    @TableField("USERNAME")
    private String username;

    @TableField("MENU_KEY")
    private String menuKey;

    @TableField("REASON")
    private String reason;

    @TableField("EXPIRE_DAYS")
    private Integer expireDays;

    /** PENDING | APPROVED | REJECTED | CANCELLED */
    @TableField("STATUS")
    private String status;

    /** 仅 PENDING 有值：USERNAME|MENU_KEY，唯一约束所在列（C19 起由应用维护） */
    @TableField("PENDING_KEY")
    private String pendingKey;

    @TableField("APPROVER")
    private String approver;

    @TableField("APPROVE_NOTE")
    private String approveNote;

    @TableField("GRANT_ID")
    private Long grantId;

    @TableField("CREATE_TIME")
    private LocalDateTime createTime;

    @TableField("DECIDE_TIME")
    private LocalDateTime decideTime;
}
