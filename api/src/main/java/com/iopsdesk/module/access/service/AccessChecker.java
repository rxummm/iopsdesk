package com.iopsdesk.module.access.service;

import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.menu.service.GroupQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 接口鉴权入口：{@code @PreAuthorize("@access.canUse('ORDER')")}。
 * 只允许出现 MENU_TYPE='MENU' 的叶子键，目录键在启动校验中会被拒绝（见 PermissionConsistencyChecker）。
 */
@Component("access")
@RequiredArgsConstructor
public class AccessChecker {

    private final AccessEvaluator accessEvaluator;
    private final GroupQueryService groupQueryService;

    public boolean canUse(String menuKey) {
        return level(menuKey) >= 2;
    }

    public boolean canView(String menuKey) {
        return level(menuKey) >= 1;
    }

    public int level(String menuKey) {
        LoginUser user = currentUser();
        if (user == null) {
            return 0;
        }
        return accessEvaluator.levelOf(user.getUsername(), groupsOf(user), menuKey);
    }

    public boolean loggedIn() {
        return currentUser() != null;
    }

    public String username() {
        LoginUser user = currentUser();
        return user == null ? null : user.getUsername();
    }

    public List<String> groupsOf(LoginUser user) {
        return groupQueryService.queryGroups(user.getUsername());
    }

    public LoginUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return authentication.getPrincipal() instanceof LoginUser user ? user : null;
    }
}
