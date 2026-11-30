package com.iopsdesk.module.notification.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通知中心（控制面表，落在 iopsdeskdb）。
 * 当前按用户存储：USERNAME 必填，避免“已读”变成全局状态。
 */
@Data
@TableName("NOTIFICATION")
public class Notification {

    @TableId(value = "ID", type = IdType.AUTO)
    private Long id;

    @TableField("USERNAME")
    private String username;

    @TableField("TITLE")
    private String title;

    @TableField("CONTENT")
    private String content;

    /** INFO / SUCCESS / WARNING / ERROR */
    @TableField("TYPE")
    private String type;

    /** 点击通知后跳转的前端路由（N-13），老数据为 NULL */
    @TableField("LINK")
    private String link;

    @TableField("READ_FLAG")
    private Boolean readFlag;

    @TableField("CREATE_TIME")
    private LocalDateTime createTime;
}
