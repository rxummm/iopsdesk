package com.iopsdesk.common.constants;

/**
 * Caffeine 缓存名唯一来源。
 * <p>
 * 缓存名既出现在 {@code CacheConfig} 的注册表，也出现在各处的 {@code getCache(name)}，
 * 字面量写错不会报错、只会让 {@code getCache} 返回 null 从而静默退化为每次查库，
 * 因此统一登记在这里。
 */
public final class CacheNames {

    public static final String MENUS = "menus";
    public static final String USER_GROUPS = "userGroups";
    public static final String EFFECTIVE_ACCESS = "effectiveAccess";

    private CacheNames() {
    }
}