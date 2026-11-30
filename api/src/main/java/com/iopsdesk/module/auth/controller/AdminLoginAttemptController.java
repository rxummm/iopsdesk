package com.iopsdesk.module.auth.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.module.audit.annotation.AuditLog;
import com.iopsdesk.module.auth.service.LoginAttemptAdminService;
import com.iopsdesk.module.auth.vo.LoginAttemptVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 登录锁定的人工干预入口。
 * <p>
 * 之前账号被锁只能等 15 分钟自动解锁（或直接改库）；线上最常见的场景是
 * “用户在开会前输错 5 次”，管理员需要一个可审计的解锁动作。
 */
@RestController
@RequestMapping("/api/v1/admin/login-attempts")
@RequiredArgsConstructor
public class AdminLoginAttemptController {

    private final LoginAttemptAdminService loginAttemptAdminService;

    @GetMapping
    @PreAuthorize("@access.canUse('SYSTEM')")
    public ApiResponse<List<LoginAttemptVO>> list() {
        return ApiResponse.ok(loginAttemptAdminService.list());
    }

    @PostMapping("/{username}/unlock")
    @PreAuthorize("@access.canUse('SYSTEM')")
    @AuditLog(action = "LOGIN_UNLOCK", target = "AUTH")
    public ApiResponse<Boolean> unlock(@PathVariable String username, HttpServletRequest request) {
        // 审计要能回答“解除了谁的锁定”，路径参数不在请求体里，只能显式塞进审计上下文
        request.setAttribute("AUDIT_DETAIL", "解除登录锁定: " + username);
        return ApiResponse.ok(loginAttemptAdminService.unlock(username));
    }
}
