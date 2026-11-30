package com.iopsdesk.module.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.util.List;

/** 批量直授/封禁（设计 §9.3） */
@Data
public class BatchGrantDTO {

    @NotBlank
    @Pattern(regexp = "USER|GROUP|EVERYONE", message = "subjectType 只能是 USER / GROUP / EVERYONE")
    private String subjectType;

    @NotEmpty(message = "subjectIds 不能为空")
    private List<String> subjectIds;

    @NotEmpty(message = "menuKeys 不能为空")
    private List<String> menuKeys;

    @NotBlank
    @Pattern(regexp = "USE|VIEW|NONE", message = "cap 只能是 USE / VIEW / NONE")
    private String cap;

    private String reason;

    /** 到期时间（ISO 字符串），为空表示永久 */
    private String expireAt;
}
