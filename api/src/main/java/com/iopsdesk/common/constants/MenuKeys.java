package com.iopsdesk.common.constants;

import java.util.Set;

/**
 * 菜单键集中登记。
 * <p>
 * {@code @PreAuthorize} 的属性值必须是编译期常量，无法写成方法调用，因此注解里仍保留
 * {@code "@access.canUse('KEY')"} 字面量；启动巡检会用 {@link #ALL} 比对注解引用的键，
 * 未登记就拒绝启动，避免改键名时漏改注解而静默失去鉴权。
 */
public final class MenuKeys {

    public static final String ROOT_PUBLIC = "ROOT_PUBLIC";
    public static final String ROOT_WORK = "ROOT_WORK";
    public static final String ROOT_OPS = "ROOT_OPS";

    public static final String SYSTEM = "SYSTEM";
    public static final String ORDER = "ORDER";
    public static final String INVENTORY_QUERY = "INVENTORY_QUERY";
    /** 隐藏叶子键：库存维护写权限，不进入侧边栏。 */
    public static final String INVENTORY_MANAGE = "INVENTORY_MANAGE";
    public static final String LOCATION = "LOCATION";

    public static final String MONITOR_JOB = "MONITOR_JOB";
    public static final String MONITOR_PERF = "MONITOR_PERF";
    public static final String MONITOR_MSG = "MONITOR_MSG";
    public static final String MONITOR_SYS = "MONITOR_SYS";

    /** 菜单树只允许这三个固定根（PARENT_KEY 为空）。 */
    public static final Set<String> ROOTS = Set.of(ROOT_PUBLIC, ROOT_WORK, ROOT_OPS);

    /** 注解与业务代码出现过的全部菜单键（含固定根），供启动巡检比对。 */
    public static final Set<String> ALL = Set.of(ROOT_PUBLIC, ROOT_WORK, ROOT_OPS,
            SYSTEM, ORDER, INVENTORY_QUERY, INVENTORY_MANAGE, LOCATION,
            MONITOR_JOB, MONITOR_PERF, MONITOR_MSG, MONITOR_SYS);

    public static boolean contains(String menuKey) {
        return ALL.contains(menuKey);
    }

    private MenuKeys() {
    }
}