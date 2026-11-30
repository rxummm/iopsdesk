package com.iopsdesk.module.admin.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 前端路由表同步到菜单配置（仅补缺失项，不覆盖已有配置） */
@Data
public class RouteSyncDTO {
    @NotBlank private String menuKey;
    private String menuName;
    private String routeName;
    private String path;
    private String component;
    /** PUBLIC | WORK | OPS */
    private String zone;
    private String ownerGroup;
    private String parentKey;
}
