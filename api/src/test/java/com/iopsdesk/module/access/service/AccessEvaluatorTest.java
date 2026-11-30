package com.iopsdesk.module.access.service;

import com.iopsdesk.module.access.entity.AccessGrant;
import com.iopsdesk.module.access.mapper.AccessGrantMapper;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 设计 §3 判定算法的单元测试。 */
class AccessEvaluatorTest {

    private AccessEvaluator evaluator;

    private static MenuPermission menu(String key, String zone, String parent) {
        MenuPermission menu = new MenuPermission();
        menu.setMenuKey(key);
        menu.setZone(zone);
        menu.setParentKey(parent);
        menu.setSortOrder(0);
        return menu;
    }

    private static AccessGrant grant(String type, String subject, String menuKey, String cap, String source) {
        AccessGrant grant = new AccessGrant();
        grant.setSubjectType(type);
        grant.setSubjectId(subject);
        grant.setMenuKey(menuKey);
        grant.setCap(cap);
        grant.setSource(source);
        grant.setStatus("ACTIVE");
        return grant;
    }

    @BeforeEach
    void setUp() {
        AccessGrantMapper grantMapper = mock(AccessGrantMapper.class);
        MenuPermissionMapper menuMapper = mock(MenuPermissionMapper.class);
        CacheManager cacheManager = new ConcurrentMapCacheManager("effectiveAccess", "menus");

        when(menuMapper.selectList(any())).thenReturn(List.of(
                menu("ROOT_PUBLIC", "PUBLIC", null),
                menu("HOME", "PUBLIC", "ROOT_PUBLIC"),
                menu("ROOT_WORK", "WORK", null),
                menu("BUSINESS", "WORK", "ROOT_WORK"),
                menu("ORDER", "WORK", "BUSINESS"),
                menu("LOCATION", "WORK", "BUSINESS"),
                menu("ROOT_OPS", "OPS", null),
                menu("SYSTEM", "OPS", "ROOT_OPS")));

        AccessGrant expired = grant("USER", "EXPIRED", "ORDER", "USE", "ADMIN");
        expired.setExpireAt(LocalDateTime.now().minusDays(1));

        when(grantMapper.selectList(any())).thenReturn(List.of(
                grant("EVERYONE", "*", "ROOT_WORK", "VIEW", "BASELINE"),
                grant("GROUP", "GRPINV", "ORDER", "USE", "BASELINE"),
                grant("GROUP", "GRPINV", "LOCATION", "VIEW", "BASELINE"),
                grant("USER", "INV2", "ORDER", "NONE", "ADMIN"),
                grant("USER", "INV1", "LOCATION", "USE", "SELF"),
                grant("USER", "ITADMIN", "*", "USE", "ADMIN"),
                expired));

        evaluator = new AccessEvaluator(grantMapper, menuMapper, cacheManager);
    }

    @Test
    void publicZoneNeedsNoGrant() {
        AccessEvaluator.Evaluation result = evaluator.evaluate("NOBODY", List.of());
        assertEquals(2, result.level("HOME"));
        assertEquals(2, result.level("ROOT_PUBLIC"));
    }

    @Test
    void groupBaselineAndPersonalCapAreAdditive() {
        AccessEvaluator.Evaluation inv1 = evaluator.evaluate("INV1", List.of("GRPINV"));
        assertEquals(2, inv1.level("ORDER"));              // 组 USE
        assertEquals(2, inv1.level("LOCATION"));           // max(组 VIEW=1, 个人 USE=2)
        assertEquals(0, inv1.level("SYSTEM"));

        AccessEvaluator.Evaluation nobody = evaluator.evaluate("NOBODY", List.of("GRPUSER"));
        assertEquals(0, nobody.level("ORDER"));
    }

    @Test
    void personalNoneOverridesEverythingAndMarksBanned() {
        AccessEvaluator.Evaluation inv2 = evaluator.evaluate("INV2", List.of("GRPINV"));
        assertEquals(0, inv2.level("ORDER"));
        assertTrue(inv2.banned().contains("ORDER"));
        assertTrue(evaluator.evaluate("INV2", List.of("GRPINV")).level("LOCATION") >= 1);
    }

    @Test
    void wildcardGivesAdminEverythingButExactNoneStillWins() {
        assertEquals(2, evaluator.levelOf("ITADMIN", List.of(), "SYSTEM"));
        assertTrue(evaluator.isAdmin("ITADMIN"));
        assertFalse(evaluator.isAdmin("INV1"));
    }

    @Test
    void expiredGrantIsIgnored() {
        assertEquals(0, evaluator.levelOf("EXPIRED", List.of("GRPUSER"), "ORDER"));
    }

    @Test
    void ancestorInheritanceMakesParentVisible() {
        AccessEvaluator.Evaluation result = evaluator.evaluate("INV1", List.of("GRPINV"));
        assertTrue(result.level("BUSINESS") >= 1);
        assertEquals(1, result.level("ROOT_WORK")); // EVERYONE VIEW
    }

    /** N-10：显式封禁目录必须连带封禁子树，且目录本身不能被祖先传播重新点亮。 */
    @Test
    void bannedDirectoryBansSubtreeAndStaysHidden() {
        AccessGrantMapper grantMapper = mock(AccessGrantMapper.class);
        MenuPermissionMapper menuMapper = mock(MenuPermissionMapper.class);
        when(menuMapper.selectList(any())).thenReturn(List.of(
                menu("ROOT_WORK", "WORK", null),
                menu("BUSINESS", "WORK", "ROOT_WORK"),
                menu("ORDER", "WORK", "BUSINESS"),
                menu("LOCATION", "WORK", "BUSINESS")));
        when(grantMapper.selectList(any())).thenReturn(List.of(
                grant("EVERYONE", "*", "ORDER", "USE", "BASELINE"),
                grant("EVERYONE", "*", "LOCATION", "USE", "BASELINE"),
                grant("USER", "BANNER", "BUSINESS", "NONE", "ADMIN")));

        AccessEvaluator isolated = new AccessEvaluator(grantMapper, menuMapper,
                new ConcurrentMapCacheManager("effectiveAccess", "menus"));
        AccessEvaluator.Evaluation result = isolated.evaluate("BANNER", List.of());

        assertEquals(0, result.level("BUSINESS"));
        assertEquals(0, result.level("ORDER"));
        assertEquals(0, result.level("LOCATION"));
        assertTrue(result.banned().contains("ORDER"));
        assertTrue(result.banned().contains("LOCATION"));
    }

    @Test
    void capOfMapping() {
        assertEquals(2, AccessEvaluator.capOf("USE"));
        assertEquals(1, AccessEvaluator.capOf("VIEW"));
        assertEquals(0, AccessEvaluator.capOf("NONE"));
        assertEquals(0, AccessEvaluator.capOf(null));
    }
}
