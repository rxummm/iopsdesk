package com.iopsdesk.module.access.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.module.access.dto.ApproverCreateDTO;
import com.iopsdesk.module.access.dto.BatchApproverDTO;
import com.iopsdesk.module.access.dto.BatchGrantDTO;
import com.iopsdesk.module.access.service.AccessApproverService;
import com.iopsdesk.module.access.service.AccessChecker;
import com.iopsdesk.module.access.service.AccessGrantService;
import com.iopsdesk.module.access.vo.AccessApproverVO;
import com.iopsdesk.module.access.vo.AccessGrantVO;
import com.iopsdesk.module.audit.annotation.AuditLog;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 管理接口（设计 §9.3）。所有变更都通过 AccessGrantService / AccessApproverService，带审计。 */
@RestController
@RequestMapping("/api/v1/admin/access")
@RequiredArgsConstructor
@PreAuthorize("@access.canUse('SYSTEM')")
public class AdminAccessController {

    private final AccessGrantService accessGrantService;
    private final AccessApproverService accessApproverService;
    private final AccessChecker accessChecker;

    @GetMapping("/grants")
    public ApiResponse<List<AccessGrantVO>> grants(
            @RequestParam(required = false) String subjectType,
            @RequestParam(required = false) String subjectId,
            @RequestParam(required = false) String menuKey) {
        return ApiResponse.ok(accessGrantService.listGrants(subjectType, subjectId, menuKey)
                .stream().map(AccessGrantVO::from).toList());
    }

    @PostMapping("/grants/batch")
    @AuditLog(action = "GRANT_BATCH", target = "ACCESS_GRANT")
    public ApiResponse<Integer> batchGrants(@Valid @RequestBody BatchGrantDTO dto) {
        return ApiResponse.ok(accessGrantService.batchGrant(dto, accessChecker.username()));
    }

    @PostMapping("/grants/{id}/revoke")
    @AuditLog(action = "GRANT_REVOKE", target = "ACCESS_GRANT")
    public ApiResponse<Void> revoke(@PathVariable Long id) {
        accessGrantService.revoke(id, accessChecker.username());
        return ApiResponse.ok();
    }

    @GetMapping("/grants/by-menu/{menuKey}")
    public ApiResponse<List<AccessGrantVO>> byMenu(@PathVariable String menuKey) {
        return ApiResponse.ok(accessGrantService.grantsByMenu(menuKey)
                .stream().map(AccessGrantVO::from).toList());
    }

    @GetMapping("/approvers")
    public ApiResponse<List<AccessApproverVO>> approvers(
            @RequestParam(required = false) String scopeType,
            @RequestParam(required = false) String scopeId) {
        return ApiResponse.ok(accessApproverService.listApprovers(scopeType, scopeId)
                .stream().map(AccessApproverVO::from).toList());
    }

    @PostMapping("/approvers")
    @AuditLog(action = "APPROVER_ADD", target = "ACCESS_APPROVER")
    public ApiResponse<Void> addApprover(@Valid @RequestBody ApproverCreateDTO dto) {
        accessApproverService.addApprover(dto.getScopeType(), dto.getScopeId(),
                dto.getUsername(), dto.getRemark());
        return ApiResponse.ok();
    }

    @PostMapping("/approvers/batch")
    @AuditLog(action = "APPROVER_BATCH_ADD", target = "ACCESS_APPROVER")
    public ApiResponse<Void> addApprovers(@Valid @RequestBody BatchApproverDTO dto) {
        accessApproverService.addApprovers(dto.getScopeType(), dto.getScopeId(),
                dto.getUsernames(), dto.getRemark());
        return ApiResponse.ok();
    }

    @DeleteMapping("/approvers/{id}")
    @AuditLog(action = "APPROVER_REMOVE", target = "ACCESS_APPROVER")
    public ApiResponse<Void> removeApprover(@PathVariable Long id) {
        accessApproverService.removeApprover(id);
        return ApiResponse.ok();
    }
}
