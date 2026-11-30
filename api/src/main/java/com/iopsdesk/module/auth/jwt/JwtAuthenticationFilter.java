package com.iopsdesk.module.auth.jwt;

import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.auth.service.TokenVersionService;
import com.iopsdesk.util.CookieUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 在 Spring Security 的 SecurityContextHolderFilter 之后执行，避免上下文被覆盖。
 * 无效/过期 token 不抛异常，交给前端通过 /auth/refresh 处理。
 * <p>
 * 除了解析签名，还要比对“用户令牌版本”：管理员强制下线后版本递增，
 * 旧 access token 立即变成匿名请求（控制库异常时同样按未认证处理，宁可 401 也不放行）。
 */
@Slf4j
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final TokenVersionService tokenVersionService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        // 认证失败一律不建立上下文；请求链只在最后走一次，避免 doFilter 被调用两次
        LoginUser user = authenticate(CookieUtil.read(request, CookieUtil.ACCESS));
        if (user != null) {
            List<GrantedAuthority> authorities = new ArrayList<>();
            authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
            for (String group : user.getGroups()) {
                authorities.add(new SimpleGrantedAuthority("GROUP_" + group.toUpperCase(Locale.ROOT)));
            }
            if (user.isSuperAdmin()) {
                authorities.add(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"));
            }
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user, null, authorities));
            // token 里的 server 优先于 cookie/请求头：避免客户端伪造 X-AS400-Server 访问未授权 LPAR。
            if (user.getServer() != null && !user.getServer().isBlank()) {
                ServerContextHolder.set(user.getServer());
            }
        }
        filterChain.doFilter(request, response);
    }

    /** 解析 + 版本校验；任何异常/版本过期都返回 null（按匿名处理）。 */
    private LoginUser authenticate(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            LoginUser user = jwtTokenProvider.parseAccess(token);
            if (!tokenVersionService.matches(user.getUsername(), user.getTokenVersion())) {
                log.debug("令牌版本已失效（强制下线）username={}", user.getUsername());
                return null;
            }
            return user;
        } catch (Exception e) {
            log.debug("忽略无效 access token: {}", e.getMessage());
            return null;
        }
    }
}
