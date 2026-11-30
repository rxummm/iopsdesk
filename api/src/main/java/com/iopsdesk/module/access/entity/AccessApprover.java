package com.iopsdesk.module.access.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 审批人名单：逐人指定，与菜单的 OWNER_GROUP（业务归属）解耦。
 * OWNER_GROUP 是组织事实，审批人是人事安排，两者混在一起会让"加入组"变成提权通道。
 */
@Data
@TableName("ACCESS_APPROVER")
public class AccessApprover {

    @TableId(value = "ID", type = IdType.AUTO)
    private Long id;

    /** GROUP | ZONE | ALL */
    @TableField("SCOPE_TYPE")
    private String scopeType;

    /** 组名 / WORK|OPS / '*' */
    @TableField("SCOPE_ID")
    private String scopeId;

    @TableField("USERNAME")
    private String username;

    @TableField("ENABLED")
    private Boolean enabled;

    @TableField("REMARK")
    private String remark;
}
