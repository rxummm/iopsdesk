package com.iopsdesk.module.menu.service;

import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.vo.MenuResponseVO;

import java.util.List;

public interface MenuPermissionService {

    MenuResponseVO getMenus(LoginUser user);

    MenuPermission findByKey(String menuKey);

    /** 与 /menus、@access.canUse 使用同一套判定（设计 §3） */
    boolean canAccess(LoginUser user, String menuKey);

    /** 管理员判定：拥有 (USER, 本人, '*', USE, ADMIN) 通配授权 */
    boolean isAdmin(String username);

    List<MenuPermission> allMenus();
}
