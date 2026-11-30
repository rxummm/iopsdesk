package com.iopsdesk.module.admin.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.common.constants.AccessConst;
import com.iopsdesk.common.constants.MenuKeys;
import com.iopsdesk.module.access.service.AccessGrantService;
import com.iopsdesk.module.access.service.PermissionCacheService;
import com.iopsdesk.module.admin.dto.MenuCreateDTO;
import com.iopsdesk.module.admin.dto.MenuUpdateDTO;
import com.iopsdesk.module.admin.dto.RouteSyncDTO;
import com.iopsdesk.module.admin.service.AdminService;
import com.iopsdesk.module.admin.vo.MenuAdminVO;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@RequiredArgsConstructor
@Service
public class AdminServiceImpl implements AdminService {

    private final MenuPermissionMapper menuPermissionMapper;
    private final AccessGrantService accessGrantService;
    private final PermissionCacheService permissionCacheService;

    @Override
    public List<MenuAdminVO> listMenus() {
        return menuPermissionMapper.selectList(new LambdaQueryWrapper<MenuPermission>()
                        .orderByAsc(MenuPermission::getSortOrder))
                .stream()
                .map(MenuAdminVO::from)
                .toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void createMenu(MenuCreateDTO dto) {
        String key = dto.getMenuKey().trim().toUpperCase(Locale.ROOT);
        if (menuPermissionMapper.selectById(key) != null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "菜单标识已存在: " + key);
        }
        MenuPermission menu = new MenuPermission();
        menu.setMenuKey(key);
        menu.setMenuName(dto.getMenuName());
        menu.setSortOrder(dto.getSortOrder() == null ? 0 : dto.getSortOrder());
        menu.setZone(dto.getZone().trim().toUpperCase(Locale.ROOT));
        menu.setOwnerGroup(blankToNull(dto.getOwnerGroup()));
        menu.setParentKey(blankToNull(dto.getParentKey()));
        menu.setMenuType(dto.getMenuType() == null
                ? AccessConst.MENU_TYPE_MENU : dto.getMenuType().toUpperCase(Locale.ROOT));
        menu.setRouteName(dto.getRouteName());
        menu.setIcon(dto.getIcon());
        menu.setEnabled(dto.getEnabled() == null || dto.getEnabled() == 1);
        menu.setVisible(dto.getVisible() == null || dto.getVisible() == 1);
        menu.setPath(blankToNull(dto.getPath()));
        menu.setComponent(blankToNull(dto.getComponent()));
        validateZone(menu);
        menuPermissionMapper.insert(menu);
        clearPermissionCaches();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateMenu(String menuKey, MenuUpdateDTO dto) {
        MenuPermission menu = menuPermissionMapper.selectById(menuKey);
        if (menu == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "菜单不存在: " + menuKey);
        }
        menu.setMenuName(dto.getMenuName());
        menu.setSortOrder(dto.getSortOrder() == null ? 0 : dto.getSortOrder());
        menu.setZone(dto.getZone().trim().toUpperCase(Locale.ROOT));
        menu.setOwnerGroup(blankToNull(dto.getOwnerGroup()));
        menu.setParentKey(blankToNull(dto.getParentKey()));
        if (dto.getMenuType() != null) {
            menu.setMenuType(dto.getMenuType().toUpperCase(Locale.ROOT));
        }
        menu.setRouteName(dto.getRouteName());
        menu.setIcon(dto.getIcon());
        menu.setEnabled(dto.getEnabled() == null || dto.getEnabled() == 1);
        menu.setVisible(dto.getVisible() == null || dto.getVisible() == 1);
        menu.setPath(blankToNull(dto.getPath()));
        menu.setComponent(blankToNull(dto.getComponent()));
        validateZone(menu);
        validateSubtreeZone(menu);
        menuPermissionMapper.updateById(menu);
        clearPermissionCaches();
    }

    /** 设计 §2.1：父子必须同 ZONE；只有三个根允许 PARENT_KEY 为空。 */
    private void validateZone(MenuPermission menu) {
        if (menu.getParentKey() != null && menu.getMenuKey().equalsIgnoreCase(menu.getParentKey())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "菜单不能以自己为父节点");
        }
        if (menu.getParentKey() == null || menu.getParentKey().isBlank()) {
            if (!MenuKeys.ROOT_PUBLIC.equals(menu.getMenuKey())
                    && !MenuKeys.ROOT_WORK.equals(menu.getMenuKey())
                    && !MenuKeys.ROOT_OPS.equals(menu.getMenuKey())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "只有三个固定根允许没有父菜单");
            }
            return;
        }
        MenuPermission parent = menuPermissionMapper.selectById(menu.getParentKey().toUpperCase(Locale.ROOT));
        if (parent == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "父菜单不存在: " + menu.getParentKey());
        }
        if (!menu.getZone().equalsIgnoreCase(parent.getZone())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "父子菜单必须属于同一 ZONE");
        }
    }

    /**
     * 改父节点的 ZONE 时必须保证整棵树仍是“父子同 ZONE”。
     * 一次性加载全部菜单，沿父链上溯校验（O(n·深度)），不再为每个子孙各查一次库；
     * visited 同时检测脏数据形成的父子环，避免启动巡检或前端递归时栈溢出。
     */
    private void validateSubtreeZone(MenuPermission menu) {
        List<MenuPermission> all = menuPermissionMapper.selectList(new LambdaQueryWrapper<>());
        Map<String, MenuPermission> byKey = new HashMap<>();
        for (MenuPermission current : all) {
            String key = upper(current.getMenuKey());
            if (key != null) {
                byKey.put(key, current);
            }
        }
        for (MenuPermission current : all) {
            String currentKey = upper(current.getMenuKey());
            if (currentKey == null) {
                continue;
            }
            Set<String> visited = new HashSet<>();
            visited.add(currentKey);
            String parentKey = upper(current.getParentKey());
            while (parentKey != null) {
                if (!visited.add(parentKey)) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST,
                            "菜单父子关系形成环: " + currentKey + " -> " + parentKey);
                }
                MenuPermission parent = byKey.get(parentKey);
                if (parent == null) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "父菜单不存在: " + parentKey);
                }
                if (!current.getZone().equalsIgnoreCase(parent.getZone())) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST,
                            "子菜单 " + currentKey + " 的 ZONE 与父菜单 " + parentKey
                                    + " 不一致，请一并调整后再保存");
                }
                parentKey = upper(parent.getParentKey());
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMenu(String menuKey) {
        if (menuPermissionMapper.selectById(menuKey) == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND, "菜单不存在: " + menuKey);
        }
        Long children = menuPermissionMapper.selectCount(new LambdaQueryWrapper<MenuPermission>()
                .eq(MenuPermission::getParentKey, menuKey));
        if (children != null && children > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "存在子菜单，不能删除: " + menuKey);
        }
        menuPermissionMapper.deleteById(menuKey);
        accessGrantService.revokeByMenu(menuKey.toUpperCase(Locale.ROOT));
        clearPermissionCaches();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int syncRoutes(List<RouteSyncDTO> routes) {
        if (routes == null || routes.isEmpty()) {
            return 0;
        }
        int created = 0;
        for (RouteSyncDTO dto : routes) {
            // 元素级校验兜底：menuKey 为空时直接给 400，不能让 trim() 抛 NPE 落成 500（B-14）
            if (dto == null || dto.getMenuKey() == null || dto.getMenuKey().isBlank()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "路由同步项缺少 menuKey");
            }
            String key = dto.getMenuKey().trim().toUpperCase(Locale.ROOT);
            if (menuPermissionMapper.selectById(key) != null) {
                continue;
            }
            MenuPermission menu = new MenuPermission();
            menu.setMenuKey(key);
            menu.setMenuName(dto.getMenuName() == null ? key : dto.getMenuName());
            menu.setSortOrder(50);
            String zone = dto.getZone() == null
                    ? AccessConst.ZONE_WORK : dto.getZone().toUpperCase(Locale.ROOT);
            menu.setZone(zone);
            menu.setOwnerGroup(blankToNull(dto.getOwnerGroup()));
            // 同步进来的路由必须挂到对应分区根，否则下次启动巡检会拒绝（设计 §2.1）
            String parent = blankToNull(dto.getParentKey());
            if (parent == null) {
                parent = AccessConst.ZONE_PUBLIC.equals(zone) ? MenuKeys.ROOT_PUBLIC
                        : AccessConst.ZONE_OPS.equals(zone) ? MenuKeys.ROOT_OPS : MenuKeys.ROOT_WORK;
            }
            menu.setParentKey(parent);
            menu.setMenuType(AccessConst.MENU_TYPE_MENU);
            menu.setRouteName(dto.getRouteName());
            menu.setPath(blankToNull(dto.getPath()));
            menu.setComponent(blankToNull(dto.getComponent()));
            menu.setEnabled(true);
            menu.setVisible(false); // 同步进来的路由先隐藏，由管理员启用
            // 与 create/update 共用同一套结构校验，避免同步出无父非根菜单或跨 ZONE 父子
            validateZone(menu);
            menuPermissionMapper.insert(menu);
            created++;
        }
        if (created > 0) {
            clearPermissionCaches();
        }
        return created;
    }

    private String blankToNull(String value) {
        return TextNormalizer.trimToNull(value);
    }

    private String upper(String value) {
        return TextNormalizer.upper(value);
    }

    private void clearPermissionCaches() {
        permissionCacheService.invalidateMenusAfterCommit();
    }
}