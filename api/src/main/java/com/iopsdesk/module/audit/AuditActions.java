package com.iopsdesk.module.audit;

/**
 * 审计动作与目标的取值。{@code @AuditLog} 注解与 Service 层手工审计共用同一套常量，
 * 避免同一动作在不同层写成不同字符串导致审计检索失效。
 */
public final class AuditActions {

    public static final String LOGIN = "LOGIN";
    public static final String LOGOUT = "LOGOUT";
    public static final String SWITCH_SERVER = "SWITCH_AS400_SERVER";

    public static final String EXPORT_EXCEL = "EXPORT_EXCEL";
    public static final String EXPORT_PDF = "EXPORT_PDF";
    public static final String IMPORT_EXCEL = "IMPORT_EXCEL";

    public static final String PERMISSION_RELOAD = "PERMISSION_RELOAD";
    public static final String ERROR_CODE_RELOAD = "ERROR_CODE_RELOAD";
    public static final String MENU_CREATE = "MENU_CREATE";
    public static final String MENU_UPDATE = "MENU_PERMISSION_CHANGE";
    public static final String MENU_DELETE = "MENU_DELETE";
    public static final String ROUTE_SYNC = "ROUTE_SYNC";

    public static final String GRANT_BATCH = "GRANT_BATCH";
    public static final String GRANT_REVOKE = "GRANT_REVOKE";
    public static final String GRANT_UPDATE = "GRANT_UPDATE";
    public static final String GRANT_REVOKE_BY_MENU = "GRANT_REVOKE_BY_MENU";

    public static final String APPROVER_ADD = "APPROVER_ADD";
    public static final String APPROVER_BATCH_ADD = "APPROVER_BATCH_ADD";
    public static final String APPROVER_REMOVE = "APPROVER_REMOVE";

    public static final String ACCESS_REQUEST_SUBMIT = "ACCESS_REQUEST_SUBMIT";
    public static final String ACCESS_REQUEST_CANCEL = "ACCESS_REQUEST_CANCEL";
    public static final String ACCESS_REQUEST_APPROVE = "ACCESS_REQUEST_APPROVE";
    public static final String ACCESS_REQUEST_REJECT = "ACCESS_REQUEST_REJECT";

    public static final String TARGET_AUTH = "AUTH";
    public static final String TARGET_SYSTEM = "SYSTEM";
    public static final String TARGET_ORDER = "ORDER";
    public static final String TARGET_MENU = "MENU";
    public static final String TARGET_ROUTE = "ROUTE";
    public static final String TARGET_ACCESS_GRANT = "ACCESS_GRANT";
    public static final String TARGET_ACCESS_APPROVER = "ACCESS_APPROVER";
    public static final String TARGET_ACCESS_REQUEST = "ACCESS_REQUEST";

    public static final String RESULT_SUCCESS = "SUCCESS";
    /** 失败结果以 {@code FAIL:异常类名} 落库，便于按前缀检索。 */
    public static final String RESULT_FAIL_PREFIX = "FAIL:";

    /** 菜单被删除等系统发起的变更，审计用户名固定记 SYSTEM。 */
    public static final String OPERATOR_SYSTEM = "SYSTEM";
    /** 未登录请求（登录失败、白名单接口）没有用户名，统一记 ANONYMOUS。 */
    public static final String OPERATOR_ANONYMOUS = "ANONYMOUS";

    private AuditActions() {
    }
}