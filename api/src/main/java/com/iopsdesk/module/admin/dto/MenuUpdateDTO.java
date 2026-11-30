package com.iopsdesk.module.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class MenuUpdateDTO {

    @NotBlank(message = "菜单名称不能为空")
    private String menuName;

    private Integer sortOrder;

    @NotBlank(message = "ZONE 不能为空")
    @Pattern(regexp = "PUBLIC|WORK|OPS", message = "ZONE 只能是 PUBLIC / WORK / OPS")
    private String zone;

    private String ownerGroup;

    private String parentKey;
    private String menuType;
    private String routeName;
    private String icon;
    private Integer enabled;
    private Integer visible;
    private String path;
    private String component;
}
