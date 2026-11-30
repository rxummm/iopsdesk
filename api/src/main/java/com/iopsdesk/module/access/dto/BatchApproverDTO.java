package com.iopsdesk.module.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.util.List;

@Data
public class BatchApproverDTO {

    @NotBlank
    @Pattern(regexp = "GROUP|ZONE|ALL", message = "scopeType 只能是 GROUP / ZONE / ALL")
    private String scopeType;

    @NotBlank
    private String scopeId;

    @NotEmpty(message = "usernames 不能为空")
    private List<String> usernames;

    private String remark;
}
