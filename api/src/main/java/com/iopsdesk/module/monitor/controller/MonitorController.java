package com.iopsdesk.module.monitor.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.module.monitor.service.MonitorService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AS400 运维监控数据。当前阶段来自 MySQL 模拟表，切换服务器后数据随路由变化。
 */
@RestController
@RequestMapping("/api/v1/monitor")
@RequiredArgsConstructor
public class MonitorController {

    private final MonitorService monitorService;

    @GetMapping("/jobs")
    @PreAuthorize("@access.canUse('MONITOR_JOB')")
    public ApiResponse<Object> jobs() {
        return ApiResponse.ok(monitorService.jobs());
    }

    @GetMapping("/performance")
    @PreAuthorize("@access.canUse('MONITOR_PERF')")
    public ApiResponse<Object> performance() {
        return ApiResponse.ok(monitorService.performance());
    }

    @GetMapping("/messages")
    @PreAuthorize("@access.canUse('MONITOR_MSG')")
    public ApiResponse<Object> messages() {
        return ApiResponse.ok(monitorService.messages());
    }

    @GetMapping("/system")
    @PreAuthorize("@access.canUse('MONITOR_SYS')")
    public ApiResponse<Object> system() {
        return ApiResponse.ok(monitorService.system());
    }
}
