package com.iopsdesk.module.notification.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.PageLimits;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.notification.service.NotificationService;
import com.iopsdesk.module.notification.service.NotificationStreamService;
import com.iopsdesk.module.notification.vo.NotificationVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 通知中心。HTTP 层当前是 permitAll，因此这里显式要求已登录；
 * 所有查询/更新都带当前用户名，不信任客户端传入的身份。
 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationStreamService notificationStreamService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<PageResult<NotificationVO>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(PageLimits.MAX_PAGE_SIZE, Math.max(1, size));
        return ApiResponse.ok(notificationService.list(currentUsername(), safePage, safeSize));
    }

    @GetMapping("/unread-count")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Long> unreadCount() {
        return ApiResponse.ok(notificationService.unreadCount(currentUsername()));
    }

    /**
     * 通知实时通道（SSE）。EventSource 自带 Cookie，因此沿用同一套认证；
     * 未登录时 SecurityConfig 会直接 401，前端停止重连并回落到轮询。
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("isAuthenticated()")
    public SseEmitter stream() {
        return notificationStreamService.subscribe(currentUsername());
    }

    @PostMapping("/{id}/read")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Boolean> markRead(@PathVariable Long id) {
        return ApiResponse.ok(notificationService.markRead(currentUsername(), id));
    }

    @PostMapping("/read-all")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Integer> markAllRead() {
        return ApiResponse.ok(notificationService.markAllRead(currentUsername()));
    }

    private String currentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof LoginUser loginUser) {
            return loginUser.getUsername();
        }
        throw new BusinessException(ErrorCode.UNAUTHORIZED);
    }
}
