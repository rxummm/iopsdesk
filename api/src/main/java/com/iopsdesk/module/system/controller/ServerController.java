package com.iopsdesk.module.system.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.config.datasource.As400Servers;
import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.audit.annotation.AuditLog;
import com.iopsdesk.module.access.service.AccessChecker;
import com.iopsdesk.module.auth.dto.TokenVO;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.auth.service.AuthService;
import com.iopsdesk.module.system.dto.ServerSwitchDTO;
import com.iopsdesk.module.system.vo.ServerVO;
import com.iopsdesk.util.CookieUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/servers")
@RequiredArgsConstructor
public class ServerController {

    private final As400Servers servers;
    private final AccessChecker accessChecker;
    private final AuthService authService;

    // 与 AuthController / application.yml 保持一致：默认 Secure，仅本地 HTTP 调试显式设为 false
    @Value("${app.cookie.secure:true}")
    private boolean cookieSecure;

    /** 登录页用：匿名可读的 LPAR 列表（不含任何用户态信息） */
    @GetMapping("/options")
    public ApiResponse<ServerVO> options() {
        String defaultServer = servers.getDefaultServer();
        return ApiResponse.ok(new ServerVO(defaultServer, null, servers.getServers(),
                servers.getServers(), servers.isFakeMode(), false));
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<ServerVO> current() {
        return ApiResponse.ok(view(currentServer(), accessChecker.currentUser()));
    }

    @PostMapping("/switch")
    // 设计：切换 LPAR 不是特权，任何登录用户都可以点；准入条件只有一条 ——
    // 目标 LPAR 的用户目录里存在该用户且处于启用状态（各 LPAR 用户目录独立）。
    // 这样业务用户在别的 LPAR 上能进去就看到那台机自己的菜单，进不去会被明确提示。
    // 例外：切回「登录时选择的 LPAR」直接放行 —— 登录机必然存在该用户，
    //       且避免用户在目标机被停用后无法返回、卡死在无权限的 LPAR 上。
    @PreAuthorize("isAuthenticated()")
    @AuditLog(action = "SWITCH_AS400_SERVER", target = "SYSTEM")
    public ApiResponse<ServerVO> switchServer(@Valid @RequestBody ServerSwitchDTO dto,
                                              HttpServletRequest request,
                                              HttpServletResponse response) {
        if (!servers.contains(dto.getServer())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "未知的 AS400 服务器: " + dto.getServer());
        }
        LoginUser user = accessChecker.currentUser();
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        String target = servers.normalize(dto.getServer());
        String from = currentServer();
        String loginServer = loginServer(user, from);
        // 审计要能回答“谁从哪台切到哪台”，而 @AuditLog 只带 action/target，
        // 这里把细节塞进请求属性，由 AuditLogAspect 写进 DETAIL。放在校验之前，
        // 使被拒绝的切换也能留下“想从哪切到哪”的证据。
        request.setAttribute("AUDIT_DETAIL",
                "from=" + from + ", to=" + target + ", loginServer=" + loginServer);
        boolean escapeToLoginServer = target.equals(loginServer);
        // 各 LPAR 用户目录独立：目标机上没有该用户或未启用就不允许进入，避免切进去处处 403。
        // 这是切换的唯一准入条件（不再引用 SYSTEM 菜单权限，切换与管理后台解耦）。
        if (!escapeToLoginServer && !authService.existsEnabled(target, user.getUsername())) {
            throw new BusinessException(ErrorCode.NO_PERMISSION,
                    "用户 " + user.getUsername() + " 在 " + target + " 上不存在或未启用，无法切换");
        }
        ServerContextHolder.set(target);
        // 权限/菜单/用户组都随 LPAR 变化，token 必须重签，否则前端仍拿旧 LPAR 的 groups 判定
        TokenVO token = authService.reissue(user.getUsername(), target, loginServer);
        CookieUtil.writeServer(response, target, cookieSecure);
        CookieUtil.writeTokens(response, token.getAccessToken(), token.getRefreshToken(), cookieSecure);
        return ApiResponse.ok(view(target, user));
    }

    private ServerVO view(String current, LoginUser user) {
        // 任何登录用户都可以尝试切换；能否真正进入由目标 LPAR 上的用户状态决定
        // （见 switchServer），因此这里始终下发全部 LPAR，不再按菜单权限裁剪。
        boolean canSwitch = user != null;
        return new ServerVO(current, loginServer(user, current), servers.getServers(),
                servers.getServers(), servers.isFakeMode(), canSwitch);
    }

    private String currentServer() {
        String context = ServerContextHolder.get();
        return context == null || !servers.contains(context) ? servers.getDefaultServer() : context;
    }

    private String loginServer(LoginUser user, String fallback) {
        if (user == null || user.getLoginServer() == null || !servers.contains(user.getLoginServer())) {
            return fallback;
        }
        return servers.normalize(user.getLoginServer());
    }
}