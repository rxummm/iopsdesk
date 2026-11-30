package com.iopsdesk.common.constants;

/**
 * 权限模型字面量：CAP / 主体类型 / 分区 / 授权来源 / 状态 / 菜单类型 / 审批范围。
 * 原先这些值在求值、写入、巡检、申请四个环节各写一份字符串，拼写漂移会让权限判定
 * 静默失效，因此收敛为唯一来源；{@code AccessEvaluator} 的公开常量保留为别名。
 */
public final class AccessConst {

    public static final String CAP_USE = "USE";
    public static final String CAP_VIEW = "VIEW";
    public static final String CAP_NONE = "NONE";

    public static final String SUBJECT_USER = "USER";
    public static final String SUBJECT_GROUP = "GROUP";
    public static final String SUBJECT_EVERYONE = "EVERYONE";

    public static final String ZONE_PUBLIC = "PUBLIC";
    public static final String ZONE_WORK = "WORK";
    public static final String ZONE_OPS = "OPS";

    public static final String SOURCE_ADMIN = "ADMIN";
    public static final String SOURCE_SELF = "SELF";

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_REVOKED = "REVOKED";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    public static final String MENU_TYPE_DIR = "DIR";
    public static final String MENU_TYPE_MENU = "MENU";

    /** 通配菜单键 / EVERYONE 与 ALL 范围的主体值。 */
    public static final String WILDCARD = "*";

    public static final String SCOPE_PRIMARY = "PRIMARY";
    public static final String SCOPE_FALLBACK = "FALLBACK";

    public static final String SCOPE_TYPE_GROUP = "GROUP";
    public static final String SCOPE_TYPE_ZONE = "ZONE";
    public static final String SCOPE_TYPE_ALL = "ALL";

    private AccessConst() {
    }
}