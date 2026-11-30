package com.iopsdesk.module.audit.aspect;

import com.iopsdesk.config.ClientIpResolver;
import com.iopsdesk.module.audit.AuditActions;
import com.iopsdesk.module.audit.AuditContext;
import com.iopsdesk.module.audit.annotation.AuditLog;
import com.iopsdesk.module.audit.service.AuditLogService;
import com.iopsdesk.module.auth.security.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class AuditLogAspect {

    private final AuditLogService auditLogService;
    private final ClientIpResolver clientIpResolver;

    @Around("@annotation(auditLog)")
    public Object around(ProceedingJoinPoint joinPoint, AuditLog auditLog) throws Throwable {
        String result = AuditActions.RESULT_SUCCESS;
        try {
            return joinPoint.proceed();
        } catch (Throwable ex) {
            result = AuditActions.RESULT_FAIL_PREFIX + ex.getClass().getSimpleName();
            throw ex;
        } finally {
            try {
                auditLogService.record(
                        MDC.get("traceId"),
                        currentUsername(),
                        auditLog.action(),
                        auditLog.target(),
                        currentIp(),
                        result,
                        detailOf(joinPoint),
                        serverOf());
            } catch (Exception e) {
                log.warn("审计日志写入失败: {}", e.getMessage());
            }
        }
    }

    /**
     * 登录发生在 ServerContextHolder 被 cookie 路由确定之前（首次登录无 server cookie），
     * 因此业务可显式指定 AUDIT_SERVER，避免把登录记录错记到默认 LPAR。
     */
    private String serverOf() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            Object server = attributes.getAttribute("AUDIT_SERVER", ServletRequestAttributes.SCOPE_REQUEST);
            if (server instanceof String text && !text.isBlank()) {
                return text;
            }
        }
        return null;
    }

    /**
     * 业务可把更精确的上下文塞进请求属性 AUDIT_DETAIL（例如“从 A 切到 B”），
     * 否则退回到方法签名，保证任何审计行至少有定位信息。
     */
    private String detailOf(ProceedingJoinPoint joinPoint) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            Object detail = attributes.getAttribute(AuditContext.DETAIL_ATTRIBUTE,
                    ServletRequestAttributes.SCOPE_REQUEST);
            if (detail instanceof String text && !text.isBlank()) {
                return text;
            }
        }
        return joinPoint.getSignature().toShortString();
    }

    private String currentUsername() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            Object attempted = attributes.getAttribute("AUDIT_USERNAME", ServletRequestAttributes.SCOPE_REQUEST);
            if (attempted instanceof String name && !name.isBlank()) {
                return name;
            }
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser user) {
            return user.getUsername();
        }
        return auth == null ? AuditActions.OPERATOR_ANONYMOUS : auth.getName();
    }

    /**
     * N-05：不再无条件信任 X-Forwarded-For，与登录限流共用同一套可信代理判定。
     * 直接访问（来源不在 trusted-proxies 中）时伪造的 XFF 一律忽略。
     */
    private String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return clientIpResolver.resolve(attributes.getRequest());
        }
        return null;
    }
}