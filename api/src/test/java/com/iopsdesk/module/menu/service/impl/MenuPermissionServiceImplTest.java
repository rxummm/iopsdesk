package com.iopsdesk.module.menu.service.impl;

import com.iopsdesk.module.access.service.AccessEvaluator;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import com.iopsdesk.module.menu.service.GroupQueryService;
import com.iopsdesk.module.menu.vo.MenuResponseVO;
import com.iopsdesk.module.menu.vo.MenuVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MenuPermissionServiceImplTest {

    private MenuPermissionServiceImpl service;
    private MenuPermissionMapper mapper;
    private AccessEvaluator evaluator;
    private GroupQueryService groupQueryService;

    private static List<MenuVO> flatten(List<MenuVO> menus) {
        List<MenuVO> result = new ArrayList<>();
        for (MenuVO menu : menus) {
            result.add(menu);
            result.addAll(flatten(menu.getChildren() == null ? List.of() : menu.getChildren()));
        }
        return result;
    }

    private static MenuPermission menu(String key, String zone, String parentKey, String type) {
        MenuPermission menu = new MenuPermission();
        menu.setMenuKey(key);
        menu.setMenuName(key);
        menu.setZone(zone);
        menu.setParentKey(parentKey);
        menu.setMenuType(type);
        menu.setEnabled(true);
        menu.setVisible(true);
        return menu;
    }

    /** 同一套构造参数，visible=false 的隐藏权限键（如 INVENTORY_MANAGE）。 */
    private static MenuPermission hiddenMenu(String key, String zone, String parentKey) {
        MenuPermission menu = menu(key, zone, parentKey, "MENU");
        menu.setVisible(false);
        return menu;
    }

    @BeforeEach
    void setUp() {
        mapper = mock(MenuPermissionMapper.class);
        groupQueryService = mock(GroupQueryService.class);
        evaluator = mock(AccessEvaluator.class);
        CacheManager cacheManager = new ConcurrentMapCacheManager("menus");

        when(mapper.selectList(any())).thenReturn(List.of(
                menu("ROOT_PUBLIC", "PUBLIC", null, "DIR"),
                menu("HOME", "PUBLIC", "ROOT_PUBLIC", "MENU"),
                menu("HELP", "PUBLIC", "ROOT_PUBLIC", "MENU"),
                menu("ABOUT", "PUBLIC", "ROOT_PUBLIC", "MENU"),
                menu("ROOT_WORK", "WORK", null, "DIR"),
                menu("BUSINESS", "WORK", "ROOT_WORK", "DIR"),
                menu("ORDER", "WORK", "BUSINESS", "MENU"),
                menu("LOCATION", "WORK", "BUSINESS", "MENU"),
                menu("ROOT_OPS", "OPS", null, "DIR"),
                menu("SYSTEM", "OPS", "ROOT_OPS", "MENU")));

        Map<String, Integer> levels = new LinkedHashMap<>();
        levels.put("ROOT_PUBLIC", 2);
        levels.put("HOME", 2);
        levels.put("HELP", 2);
        levels.put("ABOUT", 2);
        levels.put("ROOT_WORK", 1);
        levels.put("BUSINESS", 1);
        levels.put("ORDER", 2);
        levels.put("LOCATION", 1);
        levels.put("ROOT_OPS", 0);
        levels.put("SYSTEM", 0);
        when(evaluator.evaluate(anyString(), any())).thenReturn(new AccessEvaluator.Evaluation(levels, Set.of()));

        service = new MenuPermissionServiceImpl(mapper, groupQueryService, evaluator, cacheManager);
    }

    @Test
    void anonymousOnlyGetsPublicMenus() {
        MenuResponseVO response = service.getMenus(null);

        assertFalse(response.isLoggedIn());
        assertEquals(1, response.getMenus().size()); // 单个 ROOT_PUBLIC 根
        assertEquals(4, flatten(response.getMenus()).size());
        assertTrue(flatten(response.getMenus()).stream()
                .filter(m -> "MENU".equals(m.getMenuType()))
                .allMatch(m -> "PUBLIC".equals(m.getZone()) && m.getLevel() == 2 && m.isCanAccess()));
    }

    @Test
    void loggedInUserSeesLevel1AsNeedAuthAndLevel0Hidden() {
        when(groupQueryService.queryGroups("A")).thenReturn(List.of("GRPINV"));
        when(evaluator.isAdmin("A")).thenReturn(false);

        MenuResponseVO response = service.getMenus(new LoginUser("A", List.of("GRPINV"), false));
        List<MenuVO> flat = flatten(response.getMenus());

        MenuVO order = flat.stream().filter(m -> "ORDER".equals(m.getMenuKey())).findFirst().orElseThrow();
        assertEquals(2, order.getLevel());
        assertTrue(order.isCanAccess());

        MenuVO location = flat.stream().filter(m -> "LOCATION".equals(m.getMenuKey())).findFirst().orElseThrow();
        assertEquals(1, location.getLevel());
        assertFalse(location.isCanAccess());
        assertEquals("NO_PERMISSION", location.getReason());

        assertTrue(flat.stream().noneMatch(m -> "SYSTEM".equals(m.getMenuKey())));
        assertTrue(flat.stream().noneMatch(m -> "ROOT_OPS".equals(m.getMenuKey())));
        assertFalse(response.isSuperAdmin());
    }

    @Test
    void emptyDirLevel1IsPruned() {
        when(groupQueryService.queryGroups("B")).thenReturn(List.of());
        Map<String, Integer> levels = new LinkedHashMap<>();
        levels.put("ROOT_PUBLIC", 2);
        levels.put("HOME", 2);
        levels.put("HELP", 2);
        levels.put("ABOUT", 2);
        levels.put("ROOT_WORK", 1);
        levels.put("BUSINESS", 1); // 目录可见但所有子项 level=0 -> 应被剪掉
        levels.put("ORDER", 0);
        levels.put("LOCATION", 0);
        levels.put("ROOT_OPS", 0);
        levels.put("SYSTEM", 0);
        when(evaluator.evaluate("B", List.of())).thenReturn(new AccessEvaluator.Evaluation(levels, Set.of()));

        MenuResponseVO response = service.getMenus(new LoginUser("B", List.of(), false));
        assertTrue(flatten(response.getMenus()).stream().noneMatch(m -> "BUSINESS".equals(m.getMenuKey())));
    }

    @Test
    void adminFlagComesFromAccessGrantWildcard() {
        when(groupQueryService.queryGroups("ITADMIN")).thenReturn(List.of());
        when(evaluator.isAdmin("ITADMIN")).thenReturn(true);

        MenuResponseVO response = service.getMenus(new LoginUser("ITADMIN", List.of(), true));
        assertTrue(response.isSuperAdmin());
    }

    /**
     * C15 回归：INVENTORY_MANAGE 是 VISIBLE=0 的隐藏叶子键。
     * 它不能进入侧边栏菜单树，但必须出现在 capabilities 里，否则前端无法按它显隐写按钮。
     */
    @Test
    void hiddenManageKeyReachesCapabilitiesButNotMenuTree() {
        when(mapper.selectList(any())).thenReturn(List.of(
                menu("ROOT_WORK", "WORK", null, "DIR"),
                menu("INVENTORY", "WORK", "ROOT_WORK", "DIR"),
                menu("INVENTORY_QUERY", "WORK", "INVENTORY", "MENU"),
                hiddenMenu("INVENTORY_MANAGE", "WORK", "INVENTORY")));

        Map<String, Integer> levels = new LinkedHashMap<>();
        levels.put("ROOT_WORK", 1);
        levels.put("INVENTORY", 1);
        levels.put("INVENTORY_QUERY", 2);
        levels.put("INVENTORY_MANAGE", 2);
        when(groupQueryService.queryGroups("INV1")).thenReturn(List.of("GRPINV"));
        when(evaluator.evaluate("INV1", List.of("GRPINV")))
                .thenReturn(new AccessEvaluator.Evaluation(levels, Set.of()));

        MenuResponseVO response = service.getMenus(new LoginUser("INV1", List.of("GRPINV"), false));

        assertEquals(2, response.getCapabilities().get("INVENTORY_MANAGE"));
        assertTrue(flatten(response.getMenus()).stream()
                .noneMatch(m -> "INVENTORY_MANAGE".equals(m.getMenuKey())));
        assertTrue(flatten(response.getMenus()).stream()
                .anyMatch(m -> "INVENTORY_QUERY".equals(m.getMenuKey())));
    }

    /** 匿名响应也要给出 capabilities，且只包含公开菜单，不泄露隐藏键。 */
    @Test
    void anonymousCapabilitiesOnlyContainPublicMenus() {
        MenuResponseVO response = service.getMenus(null);

        assertTrue(response.getCapabilities().containsKey("HOME"));
        assertFalse(response.getCapabilities().containsKey("INVENTORY_MANAGE"));
    }
}
