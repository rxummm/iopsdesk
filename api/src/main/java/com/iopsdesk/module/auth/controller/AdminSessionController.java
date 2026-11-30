package com.iopsdesk.module.auth.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.module.audit.annotation.AuditLog;
import com.iopsdesk.module.auth.service.TokenVersionService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 会话管理：把一个用户的全部会话作废。
 * <p>
 * 之前只能逐个 refreshToken 吊销（登出时自己吊销自己），管理员无法在
 * “账号被盗 / 人员离职”时立刻止损；这里改成按用户递增令牌版本。
 */
@RestController
@RequestMapping("/api/v1/admin/sessions")
@RequiredArgsConstructor
public class AdminSessionController {

    private final TokenVersionService tokenVersionService;

    @PostMapping("/{username}/revoke")
    @PreAuthorize("@access.canUse('SYSTEM')")
    @AuditLog(action = "SESSION_REVOKE", target = "AUTH")
    public ApiResponse<Integer> revokeAll(@PathVariable String username, HttpServletRequest request) {
        String user = TextNormalizer.upperOrEmpty(username);
        if (user.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "用户名不能为空");
        }
        // 审计要能回答“强制下线了谁”
        request.setAttribute("AUDIT_DETAIL", "强制下线全部会话: " + user);
        return ApiResponse.ok(tokenVersionService.bump(user));
    }
}
