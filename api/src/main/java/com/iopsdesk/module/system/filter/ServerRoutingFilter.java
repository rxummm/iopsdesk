package com.iopsdesk.module.system.filter;

import com.iopsdesk.config.datasource.As400Servers;
import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.util.CookieUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 解析当前请求选中的 AS400 服务器，写入 ThreadLocal；未指定则用默认 US400CND。
 * 此后所有业务 Mapper 都经 RoutingDataSource 路由到该服务器的数据源。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
@RequiredArgsConstructor
public class ServerRoutingFilter extends OncePerRequestFilter {

    private final As400Servers servers;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String server = CookieUtil.readServer(request);
        if (server == null || server.isBlank()) {
            server = request.getHeader("X-AS400-Server");
        }
        ServerContextHolder.set(servers.contains(server) ? servers.normalize(server) : servers.getDefaultServer());
        try {
            filterChain.doFilter(request, response);
        } finally {
            ServerContextHolder.clear();
        }
    }
}
