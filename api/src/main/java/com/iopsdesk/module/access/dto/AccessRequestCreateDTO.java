package com.iopsdesk.module.access.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AccessRequestCreateDTO {

    @NotBlank(message = "菜单键不能为空")
    private String menuKey;

    @NotBlank(message = "申请理由不能为空")
    @Size(min = 10, max = 500, message = "申请理由不得少于 10 个字符")
    private String reason;

    @NotNull(message = "有效期不能为空")
    @Min(value = 1, message = "有效期至少 1 天")
    @Max(value = 365, message = "有效期最多 365 天")
    private Integer expireDays;
}
