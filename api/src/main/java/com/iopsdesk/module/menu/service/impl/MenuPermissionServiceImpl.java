package com.iopsdesk.module.menu.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.common.constants.CacheNames;
import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.access.service.AccessEvaluator;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import com.iopsdesk.module.menu.service.GroupQueryService;
import com.iopsdesk.module.menu.service.MenuPermissionService;
import com.iopsdesk.module.menu.vo.MenuResponseVO;
import com.iopsdesk.module.menu.vo.MenuVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 菜单下发：唯一判定源是 {@link AccessEvaluator}（设计 §3、§4）。
 * 前端只按 level 渲染：2=可用，1=可见待授权（跳申请页），0=不渲染。
 */
@Service
@RequiredArgsConstructor
public class MenuPermissionServiceImpl implements MenuPermissionService {

    private final MenuPermissionMapper menuPermissionMapper;
    private final GroupQueryService groupQueryService;
    private final AccessEvaluator accessEvaluator;
    private final CacheManager cacheManager;

    @Override
    public MenuResponseVO getMenus(LoginUser user) {
        List<MenuPermission> all = allMenus();

        if (user == null) {
            List<MenuVO> flat = all.stream()
                    .filter(this::isActive)
                    .filter(m -> AccessEvaluator.ZONE_PUBLIC.equalsIgnoreCase(norm(m.getZone())))
                    .map(m -> toVO(m, 2))
                    .toList();
            Map<String, Integer> capabilities = new LinkedHashMap<>();
            for (MenuVO menu : flat) {
                capabilities.put(menu.getMenuKey(), 2);
            }
            return new MenuResponseVO(false, null, List.of(), false, buildTree(flat), capabilities);
        }

        List<String> groups = groupQueryService.queryGroups(user.getUsername());
        AccessEvaluator.Evaluation evaluation = accessEvaluator.evaluate(user.getUsername(), groups);
        boolean admin = accessEvaluator.isAdmin(user.getUsername());

        List<MenuVO> flat = new ArrayList<>();
        for (MenuPermission menu : all) {
            if (!isActive(menu)) {
                continue;
            }
            int level = evaluation.level(menu.getMenuKey());
            if (level < 1) {
                continue;
            }
            flat.add(toVO(menu, level));
        }
        List<MenuVO> tree = pruneEmptyDirs(buildTree(flat));
        // 隐藏键（如 INVENTORY_MANAGE）不会出现在菜单树里，但按钮显隐需要它的 level
        return new MenuResponseVO(true, user.getUsername(), groups, admin, tree,
                new LinkedHashMap<>(evaluation.levels()));
    }

    @Override
    public boolean canAccess(LoginUser user, String menuKey) {
        if (user == null || menuKey == null || menuKey.isBlank()) {
            return false;
        }
        return accessEvaluator.levelOf(user.getUsername(),
                groupQueryService.queryGroups(user.getUsername()), menuKey) >= 2;
    }

    @Override
    public boolean isAdmin(String username) {
        return accessEvaluator.isAdmin(username);
    }

    @Override
    public MenuPermission findByKey(String menuKey) {
        String key = TextNormalizer.upper(menuKey);
        if (key == null) {
            return null;
        }
        return menuPermissionMapper.selectOne(new LambdaQueryWrapper<MenuPermission>()
                .eq(MenuPermission::getMenuKey, key));
    }

    @Override
    public List<MenuPermission> allMenus() {
        Cache cache = cacheManager.getCache(CacheNames.MENUS);
        if (cache == null) {
            return queryMenus();
        }
        return (List<MenuPermission>) cache.get(ServerContextHolder.cacheKey("all"), this::queryMenus);
    }

    private List<MenuPermission> queryMenus() {
        return menuPermissionMapper.selectList(new LambdaQueryWrapper<MenuPermission>()
                .orderByAsc(MenuPermission::getSortOrder));
    }

    private boolean isActive(MenuPermission menu) {
        return !Boolean.FALSE.equals(menu.getEnabled()) && !Boolean.FALSE.equals(menu.getVisible());
    }

    private MenuVO toVO(MenuPermission menu, int level) {
        MenuVO vo = new MenuVO();
        vo.setMenuKey(menu.getMenuKey());
        vo.setMenuName(menu.getMenuName());
        vo.setZone(menu.getZone());
        vo.setLevel(level);
        vo.setSortOrder(menu.getSortOrder());
        vo.setCanAccess(level == 2);
        vo.setReason(level == 1 ? "NO_PERMISSION" : null);
        vo.setParentKey(menu.getParentKey());
        vo.setMenuType(menu.getMenuType());
        vo.setRouteName(menu.getRouteName());
        // PATH 必须透出：前端 resolveMenuPath 优先用它，缺失时只能退回 routeName，
        // 而 ACCESS 的 routeName='access' 与前端路由 name='access-manage' 对不上，会点不动。
        vo.setPath(menu.getPath());
        vo.setIcon(menu.getIcon());
        return vo;
    }

    /** 方案 A：剪掉 level=1 且没有可用子项的空目录，避免侧边栏出现空壳。 */
    private List<MenuVO> pruneEmptyDirs(List<MenuVO> tree) {
        for (MenuVO node : tree) {
            node.setChildren(pruneEmptyDirs(node.getChildren()));
        }
        return tree.stream()
                .filter(node -> !("DIR".equalsIgnoreCase(node.getMenuType())
                        && node.getLevel() != null && node.getLevel() == 1
                        && (node.getChildren() == null || node.getChildren().isEmpty())))
                .sorted(Comparator.comparing(m -> m.getSortOrder() == null ? 0 : m.getSortOrder()))
                .toList();
    }

    private List<MenuVO> buildTree(List<MenuVO> flat) {
        Map<String, MenuVO> byKey = new LinkedHashMap<>();
        for (MenuVO vo : flat) {
            byKey.put(vo.getMenuKey().toUpperCase(Locale.ROOT), vo);
        }
        List<MenuVO> roots = new ArrayList<>();
        for (MenuVO vo : flat) {
            String parentKey = norm(vo.getParentKey());
            MenuVO parent = parentKey == null ? null : byKey.get(parentKey.toUpperCase(Locale.ROOT));
            if (parent == null || parent == vo) {
                roots.add(vo);
            } else {
                parent.getChildren().add(vo);
            }
        }
        roots.sort(Comparator.comparing(m -> m.getSortOrder() == null ? 0 : m.getSortOrder()));
        return roots;
    }

    private String norm(String value) {
        return TextNormalizer.upper(value);
    }
}