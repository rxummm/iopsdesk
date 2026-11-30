package com.iopsdesk.module.admin.vo;

import com.iopsdesk.module.menu.entity.MenuPermission;
import lombok.Data;

/**
 * 菜单维护接口返回体。
 * <p>
 * 字段与前端 {@code MenuManage.vue} / {@code RouteManage.vue} 一一对应：
 * 实体新增列（例如后续的审计列）不会再自动外泄，字段改名也能在编译期被发现。
 */
@Data
public class MenuAdminVO {

    private String menuKey;
    private String menuName;
    private Integer sortOrder;
    private String parentKey;
    private String menuType;
    private String routeName;
    private String icon;
    private Boolean enabled;
    private Boolean visible;
    private String path;
    private String component;
    private String zone;
    private String ownerGroup;

    public static MenuAdminVO from(MenuPermission menu) {
        if (menu == null) {
            return null;
        }
        MenuAdminVO vo = new MenuAdminVO();
        vo.setMenuKey(menu.getMenuKey());
        vo.setMenuName(menu.getMenuName());
        vo.setSortOrder(menu.getSortOrder());
        vo.setParentKey(menu.getParentKey());
        vo.setMenuType(menu.getMenuType());
        vo.setRouteName(menu.getRouteName());
        vo.setIcon(menu.getIcon());
        vo.setEnabled(menu.getEnabled());
        vo.setVisible(menu.getVisible());
        vo.setPath(menu.getPath());
        vo.setComponent(menu.getComponent());
        vo.setZone(menu.getZone());
        vo.setOwnerGroup(menu.getOwnerGroup());
        return vo;
    }
}
