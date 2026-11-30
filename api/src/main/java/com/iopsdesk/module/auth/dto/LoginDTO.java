package com.iopsdesk.module.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class LoginDTO {
    @NotBlank(message = "用户名不能为空")
    private String username;

    @NotBlank(message = "密码不能为空")
    private String password;

    /**
     * 登录选择的 AS400 服务器（LPAR）。为空时按默认 server 处理，
     * 校验密码与加载用户组都按该 LPAR 进行。
     */
    private String server;
}