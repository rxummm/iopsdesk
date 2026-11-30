package com.iopsdesk.module.access.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.access.dto.AccessRequestCreateDTO;
import com.iopsdesk.module.access.dto.DecisionDTO;
import com.iopsdesk.module.access.service.AccessCatalogService;
import com.iopsdesk.module.access.service.AccessChecker;
import com.iopsdesk.module.access.service.AccessRequestService;
import com.iopsdesk.module.access.vo.AccessRequestVO;
import com.iopsdesk.module.access.vo.CatalogItemVO;
import com.iopsdesk.module.audit.annotation.AuditLog;
import com.iopsdesk.module.menu.service.MenuPermissionService;
import com.iopsdesk.module.menu.vo.MenuVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 使用者接口（设计 §9.1）。 */
@RestController
@RequestMapping("/api/v1/access")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class AccessController {

    private final MenuPermissionService menuPermissionService;
    private final AccessCatalogService accessCatalogService;
    private final AccessRequestService accessRequestService;
    private final AccessChecker accessChecker;

    /** 当前用户菜单树（节点带 level）。前端只按 level 渲染，不自行判权。 */
    @GetMapping("/menus")
    public ApiResponse<List<MenuVO>> menus() {
        return ApiResponse.ok(menuPermissionService.getMenus(accessChecker.currentUser()).getMenus());
    }

    /** 可申请目录：只查 ZONE='WORK'，运维区物理上不出现（设计 §4.2）。 */
    @GetMapping("/catalog")
    public ApiResponse<List<CatalogItemVO>> catalog() {
        return ApiResponse.ok(accessCatalogService.catalog(accessChecker.username()));
    }

    @PostMapping("/requests")
    @AuditLog(action = "ACCESS_REQUEST_SUBMIT", target = "ACCESS_REQUEST")
    public ApiResponse<Long> submit(@Valid @RequestBody AccessRequestCreateDTO dto) {
        return ApiResponse.ok(accessRequestService.submit(accessChecker.username(),
                dto.getMenuKey(), dto.getReason(), dto.getExpireDays()));
    }

    @GetMapping("/requests/mine")
    public ApiResponse<PageResult<AccessRequestVO>> mine(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "200") int size) {
        return ApiResponse.ok(accessRequestService.myRequests(accessChecker.username(), status, page, size));
    }

    @PostMapping("/requests/{id}/cancel")
    @AuditLog(action = "ACCESS_REQUEST_CANCEL", target = "ACCESS_REQUEST")
    public ApiResponse<Void> cancel(@PathVariable Long id) {
        accessRequestService.cancel(id, accessChecker.username());
        return ApiResponse.ok();
    }

    @GetMapping("/requests/inbox")
    public ApiResponse<PageResult<AccessRequestVO>> inbox(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "200") int size) {
        return ApiResponse.ok(accessRequestService.inbox(accessChecker.username(), page, size));
    }

    @PostMapping("/requests/{id}/approve")
    @AuditLog(action = "ACCESS_REQUEST_APPROVE", target = "ACCESS_REQUEST")
    public ApiResponse<Void> approve(@PathVariable Long id,
                                     @RequestBody(required = false) DecisionDTO body) {
        accessRequestService.approve(id, accessChecker.username(), body == null ? null : body.getNote());
        return ApiResponse.ok();
    }

    @PostMapping("/requests/{id}/reject")
    @AuditLog(action = "ACCESS_REQUEST_REJECT", target = "ACCESS_REQUEST")
    public ApiResponse<Void> reject(@PathVariable Long id,
                                    @RequestBody(required = false) DecisionDTO body) {
        accessRequestService.reject(id, accessChecker.username(), body == null ? null : body.getNote());
        return ApiResponse.ok();
    }
}