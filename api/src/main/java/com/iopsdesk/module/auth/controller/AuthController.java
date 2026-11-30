package com.iopsdesk.module.auth.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.config.datasource.As400Servers;
import com.iopsdesk.module.audit.annotation.AuditLog;
import com.iopsdesk.module.auth.dto.LoginDTO;
import com.iopsdesk.module.auth.dto.LoginResultVO;
import com.iopsdesk.module.auth.dto.TokenVO;
import com.iopsdesk.module.auth.service.AuthService;
import com.iopsdesk.module.auth.service.LoginRateLimiter;
import com.iopsdesk.util.CookieUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final As400Servers servers;
    private final LoginRateLimiter loginRateLimiter;

    @Value("${app.cookie.secure:true}")
    private boolean cookieSecure;

    @PostMapping("/login")
    @AuditLog(action = "LOGIN", target = "AUTH")
    public ApiResponse<LoginResultVO> login(@Valid @RequestBody LoginDTO dto,
                                      HttpServletRequest request,
                                      HttpServletResponse response) {
        // 供审计切面记录“失败的登录尝试”的用户名（限流拒绝的请求也要留下是谁在试）
        request.setAttribute("AUDIT_USERNAME", dto.getUsername());
        // IP 限流放在最前面：脚本化的密码喷洒在到达 Signon 之前就该被拦住，
        // 否则按用户名的失败锁定永远不会触发（每个用户名只试一次）。
        loginRateLimiter.check(request, dto.getUsername());
        String server = resolveServer(dto.getServer());
        // 登录时 cookie 还没有 server，路由上下文是默认库；审计必须记到用户实际选择的 LPAR
        request.setAttribute("AUDIT_SERVER", server);
        TokenVO token;
        try {
            token = authService.login(dto.getUsername(), dto.getPassword(), server);
        } catch (BusinessException e) {
            if (e.getCode() == ErrorCode.LOGIN_FAILED.getCode()) {
                // 按 IP 汇总失败：密码喷洒在每用户名 5 次锁定之前就会被整段拦住
                loginRateLimiter.recordFailure(request);
            }
            throw e;
        }
        loginRateLimiter.recordSuccess(request);
        // 登录即锁定 LPAR：cookie 供未登录请求（如匿名菜单）路由，token 内的 srv 声明才是权威
        CookieUtil.writeServer(response, server, cookieSecure);
        CookieUtil.writeTokens(response, token.getAccessToken(), token.getRefreshToken(), cookieSecure);
        // 令牌只走 HttpOnly Cookie，响应体不再回传，避免 XSS 直接读取 refreshToken
        return ApiResponse.ok(new LoginResultVO(token.getExpiresIn()));
    }

    @PostMapping("/refresh")
    public ApiResponse<LoginResultVO> refresh(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = CookieUtil.read(request, CookieUtil.REFRESH);
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        TokenVO token = authService.refresh(refreshToken);
        CookieUtil.writeTokens(response, token.getAccessToken(), token.getRefreshToken(), cookieSecure);
        return ApiResponse.ok(new LoginResultVO(token.getExpiresIn()));
    }

    @PostMapping("/logout")
    @AuditLog(action = "LOGOUT", target = "AUTH")
    public ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        // 登出即吊销当前 refreshToken；access token 寿命只有 30 分钟，不再额外维护黑名单
        authService.revokeRefresh(CookieUtil.read(request, CookieUtil.REFRESH));
        CookieUtil.clearTokens(response, cookieSecure);
        CookieUtil.clearServer(response, cookieSecure);
        return ApiResponse.ok();
    }

    private String resolveServer(String requested) {
        if (requested == null || requested.isBlank()) {
            return servers.getDefaultServer();
        }
        if (!servers.contains(requested)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "未知的 AS400 服务器: " + requested);
        }
        return servers.normalize(requested);
    }
}