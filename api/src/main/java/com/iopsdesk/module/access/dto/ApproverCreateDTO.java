package com.iopsdesk.module.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class ApproverCreateDTO {

    @NotBlank
    @Pattern(regexp = "GROUP|ZONE|ALL", message = "scopeType 只能是 GROUP / ZONE / ALL")
    private String scopeType;

    @NotBlank(message = "scopeId 不能为空")
    private String scopeId;

    @NotBlank(message = "username 不能为空")
    private String username;

    private String remark;
}
