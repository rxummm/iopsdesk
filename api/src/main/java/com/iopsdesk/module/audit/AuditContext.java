package com.iopsdesk.module.audit;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Service 层向 {@code @AuditLog} 切面补充业务细节（例如 requestId、主体与菜单）。
 * <p>
 * 审计落库统一由切面负责，Service 不再直接写库；这里只把细节塞进请求属性，
 * 由 {@code AuditLogAspect} 读取。无请求上下文（单测、定时任务）时静默忽略。
 */
public final class AuditContext {

    public static final String DETAIL_ATTRIBUTE = "AUDIT_DETAIL";

    public static void detail(String detail) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            attributes.setAttribute(DETAIL_ATTRIBUTE, detail, ServletRequestAttributes.SCOPE_REQUEST);
        }
    }

    public static void detail(String format, Object... args) {
        detail(String.format(format, args));
    }

    private AuditContext() {
    }
}