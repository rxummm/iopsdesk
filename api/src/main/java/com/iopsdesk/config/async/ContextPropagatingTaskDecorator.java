package com.iopsdesk.config.async;

import com.iopsdesk.config.datasource.ServerContextHolder;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Map;

/**
 * @Async 线程默认不继承 ThreadLocal。这里显式传递 traceId(MDC)、SecurityContext 与数据源路由 key。
 */
public class ContextPropagatingTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        Map<String, String> mdc = MDC.getCopyOfContextMap();
        SecurityContext securityContext = SecurityContextHolder.getContext();
        String server = ServerContextHolder.get();

        return () -> {
            try {
                if (mdc != null) {
                    MDC.setContextMap(mdc);
                }
                SecurityContext copy = SecurityContextHolder.createEmptyContext();
                copy.setAuthentication(securityContext.getAuthentication());
                SecurityContextHolder.setContext(copy);
                ServerContextHolder.set(server);
                runnable.run();
            } finally {
                MDC.clear();
                SecurityContextHolder.clearContext();
                ServerContextHolder.clear();
            }
        };
    }
}
