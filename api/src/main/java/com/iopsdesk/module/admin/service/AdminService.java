package com.iopsdesk.module.admin.service;

import com.iopsdesk.module.admin.dto.MenuCreateDTO;
import com.iopsdesk.module.admin.dto.MenuUpdateDTO;
import com.iopsdesk.module.admin.dto.RouteSyncDTO;
import com.iopsdesk.module.admin.vo.MenuAdminVO;

import java.util.List;

public interface AdminService {
    /** 菜单维护接口只返回 VO，实体列变更不再直接暴露给前端。 */
    List<MenuAdminVO> listMenus();

    void createMenu(MenuCreateDTO dto);

    void updateMenu(String menuKey, MenuUpdateDTO dto);

    void deleteMenu(String menuKey);

    int syncRoutes(List<RouteSyncDTO> routes);
}
