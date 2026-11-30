package com.iopsdesk.module.auth.security;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 当前登录主体，作为 SecurityContext 中的 principal。
 * server = 本次请求实际使用的 LPAR（随切换变化）；loginServer = 登录时选择的 LPAR（逃生口依据）。
 */
@Data
@NoArgsConstructor
public class LoginUser {
    private String username;
    private List<String> groups = new ArrayList<>();
    private boolean superAdmin;
    private String server;
    private String loginServer;
    /** 签发时的用户令牌版本；比控制库当前版本旧即视为已被强制下线（旧 token 无此声明为 0） */
    private int tokenVersion;

    public LoginUser(String username, List<String> groups, boolean superAdmin) {
        this(username, groups, superAdmin, null, null);
    }

    public LoginUser(String username, List<String> groups, boolean superAdmin, String server, String loginServer) {
        this.username = username;
        this.groups = groups == null ? new ArrayList<>() : groups;
        this.superAdmin = superAdmin;
        this.server = server;
        this.loginServer = loginServer;
    }
}