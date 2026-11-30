package com.iopsdesk.config.datasource;

import java.util.function.Supplier;

/**
 * 当前请求选中的 AS400 服务器。切换后所有业务查询/操作都路由到该服务器的数据源。
 * @Async 线程由 ContextPropagatingTaskDecorator 显式传递。
 */
public final class ServerContextHolder {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    /**
     * 缓存键前缀：所有「按 LPAR 隔离」的缓存都必须带上它，
     * 否则切换 LPAR 后会读到上一台机器的菜单/权限，即缓存串味。
     * 无上下文时（启动巡检、单元测试）用固定哨兵，保证键稳定。
     */
    private static final String NO_CONTEXT = "DEFAULT";

    private ServerContextHolder() {
    }

    public static void set(String server) {
        CURRENT.set(server);
    }

    public static String get() {
        return CURRENT.get();
    }

    /** 缓存键前缀：{@code server|...} */
    public static String cacheKey(String suffix) {
        String server = CURRENT.get();
        return (server == null || server.isBlank() ? NO_CONTEXT : server) + "|" + suffix;
    }

    public static void clear() {
        CURRENT.remove();
    }

    /**
     * 在指定 LPAR 上下文执行并恢复原值：切换逻辑只写这一处，
     * 避免各处手写「保存 → set → finally 恢复」时漏掉恢复导致线程串味。
     */
    public static <T> T runWith(String server, Supplier<T> action) {
        String previous = CURRENT.get();
        CURRENT.set(server);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}