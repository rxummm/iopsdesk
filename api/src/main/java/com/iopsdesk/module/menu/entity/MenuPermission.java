package com.iopsdesk.module.menu.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 菜单树节点。菜单三分由非空 ZONE 与固定三根在结构上保证（设计 §2.1）。
 * 旧的 ACCESS_LEVEL / ALLOWED_GROUPS / REQUIRE_USER_GRANT 已由 C9 删除，
 * 授权语义统一由 ACCESS_GRANT 的三值 CAP 表达。
 */
@Data
@TableName("MENU_PERMISSION")
public class MenuPermission {

    /** 自然主键，不是自增列 */
    @TableId(value = "MENU_KEY", type = IdType.INPUT)
    private String menuKey;

    @TableField("MENU_NAME")
    private String menuName;

    @TableField("SORT_ORDER")
    private Integer sortOrder;

    @TableField("PARENT_KEY")
    private String parentKey;

    /** DIR / MENU。@PreAuthorize 只允许引用 MENU 叶子键 */
    @TableField("MENU_TYPE")
    private String menuType;

    @TableField("ROUTE_NAME")
    private String routeName;

    @TableField("ICON")
    private String icon;

    @TableField("ENABLED") private Boolean enabled;
    @TableField("VISIBLE") private Boolean visible;
    @TableField("PATH") private String path;
    @TableField("COMPONENT") private String component;

    /** PUBLIC / WORK / OPS 三区，NOT NULL */
    @TableField("ZONE")
    private String zone;

    /** 业务归属组（决定审批范围，不是审批人池） */
    @TableField("OWNER_GROUP")
    private String ownerGroup;
}
