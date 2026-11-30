package com.iopsdesk.module.audit.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("AUDIT_LOG")
public class AuditLog {

    @TableId(value = "ID", type = IdType.AUTO)
    private Long id;

    @TableField("TRACE_ID")
    private String traceId;

    @TableField("USERNAME")
    private String username;

    @TableField("ACTION")
    private String action;

    @TableField("TARGET")
    private String target;

    /** 审计发生时的 LPAR：AUDIT_LOG 全局集中，靠这一列回答“谁在哪台机器上做了什么” */
    @TableField("SERVER")
    private String server;

    @TableField("IP")
    private String ip;

    @TableField("RESULT")
    private String result;

    @TableField("DETAIL")
    private String detail;

    @TableField(value = "CREATE_TIME", fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}