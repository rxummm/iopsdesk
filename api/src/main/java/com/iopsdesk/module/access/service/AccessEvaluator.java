package com.iopsdesk.module.access.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.common.constants.AccessConst;
import com.iopsdesk.common.constants.CacheNames;
import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.access.entity.AccessGrant;
import com.iopsdesk.module.access.mapper.AccessGrantMapper;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 权限求值内核（设计文档 §3.1）：
 * <pre>
 *   PUBLIC 区            -> level = 2，不读任何授权数据
 *   base = max(EVERYONE, 各 GROUP)              // 叠加
 *   p    = 个人行（精确键优先，'*' 兜底）        // 至多一条
 *   p == NONE -> level = 0（强制隐藏，压过一切） // 可 DENY
 *   否则      -> level = max(base, p)            // 提升或维持
 *   最后向上传播：level>=1 的菜单，其祖先至少为 1
 * </pre>
 * 结果按用户缓存，授权变更时失效（见 {@link #evictAll()}）。
 */
@Service
@RequiredArgsConstructor
public class AccessEvaluator {

    /** 常量统一来源见 {@link AccessConst}；这里保留别名，避免调用方大范围改动。 */
    public static final String CAP_USE = AccessConst.CAP_USE;
    public static final String CAP_VIEW = AccessConst.CAP_VIEW;
    public static final String CAP_NONE = AccessConst.CAP_NONE;

    public static final String SUBJECT_USER = AccessConst.SUBJECT_USER;
    public static final String SUBJECT_GROUP = AccessConst.SUBJECT_GROUP;
    public static final String SUBJECT_EVERYONE = AccessConst.SUBJECT_EVERYONE;

    public static final String ZONE_PUBLIC = AccessConst.ZONE_PUBLIC;
    public static final String ZONE_WORK = AccessConst.ZONE_WORK;
    public static final String ZONE_OPS = AccessConst.ZONE_OPS;

    private static final String WILDCARD = AccessConst.WILDCARD;
    static final String CACHE_NAME = CacheNames.EFFECTIVE_ACCESS;

    private final AccessGrantMapper accessGrantMapper;
    private final MenuPermissionMapper menuPermissionMapper;
    private final CacheManager cacheManager;

    /** levels: menuKey -> 0/1/2；banned: 个人行 CAP=NONE 的菜单键集合 */
    public record Evaluation(Map<String, Integer> levels, Set<String> banned) {
        public int level(String menuKey) {
            if (menuKey == null) {
                return 0;
            }
            return levels.getOrDefault(menuKey.toUpperCase(Locale.ROOT), 0);
        }
    }

    public Evaluation evaluate(String username, List<String> groups) {
        String user = TextNormalizer.upper(username);
        List<String> normalizedGroups = TextNormalizer.upperList(groups);
        if (user == null) {
            return new Evaluation(publicLevels(), Set.of());
        }
        // 每台 LPAR 的菜单与授权是两套数据，缓存键必须带 server 前缀
        String key = ServerContextHolder.cacheKey(user + "|" + String.join(",", normalizedGroups));
        Cache cache = cacheManager.getCache(CACHE_NAME);
        if (cache != null) {
            Cache.ValueWrapper cached = cache.get(key);
            if (cached != null && cached.get() instanceof Evaluation evaluation) {
                return evaluation;
            }
        }
        Evaluation computed = compute(user, normalizedGroups);
        if (cache != null) {
            cache.put(key, computed);
        }
        return computed;
    }

    public int levelOf(String username, List<String> groups, String menuKey) {
        return evaluate(username, groups).level(menuKey);
    }

    /** 管理员 = 拥有 (USER, 本人, '*') 且 SOURCE=ADMIN 的 USE 通配 */
    public boolean isAdmin(String username) {
        String user = TextNormalizer.upper(username);
        if (user == null) {
            return false;
        }
        // 直接按 (主体, 菜单, 来源) 下推到 SQL，不再每次全表扫描
        List<AccessGrant> adminGrants = activeGrants(new LambdaQueryWrapper<AccessGrant>()
                .eq(AccessGrant::getSubjectType, SUBJECT_USER)
                .eq(AccessGrant::getSubjectId, user)
                .eq(AccessGrant::getMenuKey, WILDCARD)
                .eq(AccessGrant::getSource, "ADMIN"))
                .stream()
                // SQL 已下推，这里再断言一次：兼容 mock / 非 MySQL 实现，防止误判提权
                .filter(grant -> SUBJECT_USER.equals(grant.getSubjectType()))
                .filter(grant -> user.equals(TextNormalizer.upper(grant.getSubjectId())))
                .filter(grant -> WILDCARD.equals(grant.getMenuKey()))
                .filter(grant -> "ADMIN".equalsIgnoreCase(grant.getSource()))
                .toList();
        if (adminGrants.isEmpty()) {
            return false;
        }
        String bestCap = adminGrants.stream()
                .map(AccessGrant::getCap)
                .max((a, b) -> Integer.compare(capOf(a), capOf(b)))
                .orElse(null);
        return capOf(bestCap) == 2;
    }

    /** 缓存失效请走 {@link PermissionCacheService}，不要在各业务里直接调用。 */
    public void evictAll() {
        Cache cache = cacheManager.getCache(CACHE_NAME);
        if (cache != null) {
            cache.clear();
        }
    }

    private Evaluation compute(String username, List<String> groups) {
        List<AccessGrant> grants = activeGrants(subjectScoped(username, groups));
        List<MenuPermission> menus = menus();
        Map<String, MenuPermission> byKey = new LinkedHashMap<>();
        for (MenuPermission menu : menus) {
            byKey.put(TextNormalizer.upper(menu.getMenuKey()), menu);
        }

        Map<String, String> everyone = new HashMap<>();
        Map<String, Map<String, String>> byGroup = new HashMap<>();
        Map<String, String> userExact = new HashMap<>();
        String userWildcard = null;

        for (AccessGrant grant : grants) {
            String type = TextNormalizer.upper(grant.getSubjectType());
            String menuKey = TextNormalizer.upper(grant.getMenuKey());
            String cap = TextNormalizer.upper(grant.getCap());
            if (type == null || menuKey == null || cap == null) {
                continue;
            }
            // 运维区只接受管理员直授：BASELINE/SELF 即使写进库也不参与求值，
            // 防止组基线把 OPS 权限意外扩散（写入口已有校验，这里做求值兜底）。
            MenuPermission menuDefinition = byKey.get(menuKey);
            if (menuDefinition != null
                    && ZONE_OPS.equals(TextNormalizer.upper(menuDefinition.getZone()))
                    && !AccessConst.SOURCE_ADMIN.equalsIgnoreCase(grant.getSource())) {
                continue;
            }
            if (SUBJECT_EVERYONE.equals(type)) {
                everyone.merge(menuKey, cap, this::wider);
            } else if (SUBJECT_GROUP.equals(type)) {
                String group = TextNormalizer.upper(grant.getSubjectId());
                if (group == null) {
                    continue;
                }
                byGroup.computeIfAbsent(group, ignored -> new HashMap<>()).merge(menuKey, cap, this::wider);
            } else if (SUBJECT_USER.equals(type)) {
                String subject = TextNormalizer.upper(grant.getSubjectId());
                if (!username.equals(subject)) {
                    continue;
                }
                if (WILDCARD.equals(menuKey)) {
                    userWildcard = userWildcard == null ? cap : wider(userWildcard, cap);
                } else {
                    userExact.merge(menuKey, cap, this::wider);
                }
            }
        }

        Map<String, Integer> levels = new LinkedHashMap<>();
        Set<String> banned = new HashSet<>();

        for (MenuPermission menu : menus) {
            String menuKey = TextNormalizer.upper(menu.getMenuKey());
            if (menuKey == null) {
                continue;
            }
            if (ZONE_PUBLIC.equals(TextNormalizer.upper(menu.getZone()))) {
                levels.put(menuKey, 2);
                continue;
            }

            int base = capOf(everyone.get(menuKey));
            for (String group : groups) {
                Map<String, String> groupGrants = byGroup.get(group);
                if (groupGrants != null) {
                    base = Math.max(base, capOf(groupGrants.get(menuKey)));
                }
            }

            String personal = personalCap(userExact.get(menuKey), userWildcard);
            int level;
            if (CAP_NONE.equals(personal)) {
                level = 0;
                banned.add(menuKey);
            } else {
                level = Math.max(base, capOf(personal));
            }
            levels.put(menuKey, level);
        }

        // N-10：封禁目录必须连带封禁整棵子树，否则"封禁 BUSINESS 收回整块业务"会变成
        // "目录被祖先传播重新点亮为可见 + 子菜单照旧可用"的自相矛盾状态。
        Map<String, List<String>> children = new HashMap<>();
        for (MenuPermission menu : menus) {
            String parent = TextNormalizer.upper(menu.getParentKey());
            if (parent != null) {
                children.computeIfAbsent(parent, ignored -> new ArrayList<>())
                        .add(TextNormalizer.upper(menu.getMenuKey()));
            }
        }
        Deque<String> pending = new ArrayDeque<>(banned);
        while (!pending.isEmpty()) {
            String parent = pending.poll();
            for (String child : children.getOrDefault(parent, List.of())) {
                if (banned.add(child)) {
                    levels.put(child, 0);
                    pending.add(child);
                }
            }
        }

        // 向上继承：可见节点的祖先链至少可见，避免"孤儿菜单"被顶到根上。
        // 但被显式封禁（含其子树）的祖先不能被重新点亮。
        for (String menuKey : new ArrayList<>(levels.keySet())) {
            if (levels.getOrDefault(menuKey, 0) < 1 || banned.contains(menuKey)) {
                continue;
            }
            MenuPermission current = byKey.get(menuKey);
            Set<String> visited = new HashSet<>();
            while (current != null && visited.add(TextNormalizer.upper(current.getMenuKey()))) {
                String parentKey = TextNormalizer.upper(current.getParentKey());
                if (parentKey == null || banned.contains(parentKey)) {
                    break;
                }
                levels.merge(parentKey, 1, Math::max);
                current = byKey.get(parentKey);
            }
        }

        return new Evaluation(levels, banned);
    }

    /** 精确键优先；'*' 只能在其更宽时生效，但精确键的 NONE 永远优先（显式封禁） */
    private String personalCap(String exact, String wildcard) {
        if (CAP_NONE.equals(exact)) {
            return CAP_NONE;
        }
        if (exact == null) {
            return wildcard;
        }
        if (wildcard == null) {
            return exact;
        }
        return wider(exact, wildcard);
    }

    private Map<String, Integer> publicLevels() {
        Map<String, Integer> levels = new LinkedHashMap<>();
        for (MenuPermission menu : menus()) {
            if (ZONE_PUBLIC.equals(TextNormalizer.upper(menu.getZone()))) {
                levels.put(TextNormalizer.upper(menu.getMenuKey()), 2);
            }
        }
        return levels;
    }

    /**
     * 只把「与本人相关」的三类主体下推到 SQL：EVERYONE / 本人在的 GROUP / 本人 USER。
     * 冷缓存时不再把整表 ACTIVE 授权拉进内存（复查 P3-6）。
     */
    private LambdaQueryWrapper<AccessGrant> subjectScoped(String username, List<String> groups) {
        LambdaQueryWrapper<AccessGrant> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(scope -> {
            scope.eq(AccessGrant::getSubjectType, SUBJECT_EVERYONE)
                    .or(inner -> inner.eq(AccessGrant::getSubjectType, SUBJECT_USER)
                            .eq(AccessGrant::getSubjectId, username));
            if (!groups.isEmpty()) {
                scope.or(inner -> inner.eq(AccessGrant::getSubjectType, SUBJECT_GROUP)
                        .in(AccessGrant::getSubjectId, groups));
            }
        });
        return wrapper;
    }

    /** 带额外条件的有效授权查询（管理员判定等），避免把全表拉进内存。 */
    private List<AccessGrant> activeGrants(LambdaQueryWrapper<AccessGrant> wrapper) {
        LocalDateTime now = LocalDateTime.now();
        wrapper.eq(AccessGrant::getStatus, AccessConst.STATUS_ACTIVE)
                // 只把到期条件下推到 SQL：(STATUS, EXPIRE_AT) 索引生效。
                // 用绑定参数而不是 NOW()：NOW() 是 MySQL 方言，Db2 for i 需 CURRENT TIMESTAMP；
                // EFFECTIVE_FROM 同样留给 Java 侧判断，避免 DB/JVM 时钟偏差误判刚批准的授权。
                .apply("(EXPIRE_AT IS NULL OR EXPIRE_AT > {0})", now);
        return accessGrantMapper.selectList(wrapper).stream()
                .filter(grant -> grant.getEffectiveFrom() == null || !grant.getEffectiveFrom().isAfter(now))
                .filter(grant -> grant.getExpireAt() == null || grant.getExpireAt().isAfter(now))
                .toList();
    }

    public List<MenuPermission> menus() {
        Cache cache = cacheManager.getCache(CacheNames.MENUS);
        if (cache == null) {
            return menuPermissionMapper.selectList(new LambdaQueryWrapper<MenuPermission>()
                    .orderByAsc(MenuPermission::getSortOrder));
        }
        return (List<MenuPermission>) cache.get(ServerContextHolder.cacheKey("all"),
                () -> menuPermissionMapper.selectList(
                        new LambdaQueryWrapper<MenuPermission>().orderByAsc(MenuPermission::getSortOrder)));
    }

    private String wider(String left, String right) {
        return capOf(left) >= capOf(right) ? left : right;
    }

    public static int capOf(String cap) {
        if (cap == null) {
            return 0;
        }
        return switch (cap.toUpperCase(Locale.ROOT)) {
            case CAP_USE -> 2;
            case CAP_VIEW -> 1;
            default -> 0;
        };
    }

}