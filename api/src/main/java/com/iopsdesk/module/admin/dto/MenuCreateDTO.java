package com.iopsdesk.module.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class MenuCreateDTO {
    @NotBlank private String menuKey;
    @NotBlank private String menuName;
    private Integer sortOrder;

    /** PUBLIC | WORK | OPS（非空，结构分区） */
    @NotBlank
    @Pattern(regexp = "PUBLIC|WORK|OPS", message = "ZONE 只能是 PUBLIC / WORK / OPS")
    private String zone;

    /** 业务归属组，决定审批范围，可为空 */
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
