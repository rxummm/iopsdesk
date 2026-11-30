package com.iopsdesk.module.access.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.module.access.vo.CatalogItemVO;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import com.iopsdesk.module.menu.service.GroupQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * 可申请目录。只查 ZONE='WORK' 的 MENU 叶子；原本写在 Controller 里的 Mapper 查询下沉到这里。
 */
@Service
@RequiredArgsConstructor
public class AccessCatalogService {

    private final MenuPermissionMapper menuPermissionMapper;
    private final AccessEvaluator accessEvaluator;
    private final GroupQueryService groupQueryService;

    public List<CatalogItemVO> catalog(String username) {
        AccessEvaluator.Evaluation evaluation =
                accessEvaluator.evaluate(username, groupQueryService.queryGroups(username));
        return menuPermissionMapper.selectList(new LambdaQueryWrapper<MenuPermission>()
                        .eq(MenuPermission::getZone, AccessEvaluator.ZONE_WORK)
                        .eq(MenuPermission::getMenuType, "MENU")
                        .eq(MenuPermission::getEnabled, true)
                        .orderByAsc(MenuPermission::getSortOrder))
                .stream()
                .filter(menu -> evaluation.level(menu.getMenuKey()) < 2)
                .filter(menu -> !evaluation.banned().contains(
                        menu.getMenuKey().toUpperCase(Locale.ROOT)))
                .map(menu -> new CatalogItemVO(menu.getMenuKey(), menu.getMenuName(), menu.getZone(),
                        menu.getOwnerGroup(), evaluation.level(menu.getMenuKey())))
                .toList();
    }
}
