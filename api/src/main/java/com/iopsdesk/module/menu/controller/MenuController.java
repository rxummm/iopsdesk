package com.iopsdesk.module.menu.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.menu.service.MenuPermissionService;
import com.iopsdesk.module.menu.vo.MenuResponseVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 必须匿名可访问：无有效 JWT 只返回 PUBLIC 菜单。
 */
@RestController
@RequestMapping("/api/v1/menus")
@RequiredArgsConstructor
public class MenuController {

    private final MenuPermissionService menuPermissionService;

    @GetMapping
    public ApiResponse<MenuResponseVO> menus() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        LoginUser user = null;
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof LoginUser loginUser) {
            user = loginUser;
        }
        return ApiResponse.ok(menuPermissionService.getMenus(user));
    }
}
