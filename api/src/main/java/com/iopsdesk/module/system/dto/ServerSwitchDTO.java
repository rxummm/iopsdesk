package com.iopsdesk.module.system.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ServerSwitchDTO {
    @NotBlank(message = "server 不能为空")
    private String server;
}
