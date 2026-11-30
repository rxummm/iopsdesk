package com.iopsdesk.module.audit.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.audit.dto.AuditLogQuery;
import com.iopsdesk.module.audit.service.AuditLogService;
import com.iopsdesk.module.audit.vo.AuditLogVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审计日志查询（只读）。
 * <p>
 * 刻意只提供 GET：审计表只增不改，不提供任何修改/删除入口。
 * 权限沿用 SYSTEM（与菜单管理、授权管理一致），审计数据不对普通业务用户开放。
 */
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
@RequiredArgsConstructor
@Validated
public class AuditLogController {

    private final AuditLogService auditLogService;

    @GetMapping
    @PreAuthorize("@access.canUse('SYSTEM')")
    public ApiResponse<PageResult<AuditLogVO>> page(@Valid AuditLogQuery query) {
        return ApiResponse.ok(auditLogService.query(query));
    }
}
