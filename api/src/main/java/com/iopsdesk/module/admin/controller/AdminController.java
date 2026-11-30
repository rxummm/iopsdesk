package com.iopsdesk.module.admin.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.ErrorCodeRegistry;
import com.iopsdesk.module.access.service.PermissionCacheService;
import com.iopsdesk.module.admin.dto.MenuCreateDTO;
import com.iopsdesk.module.admin.dto.RouteSyncDTO;
import com.iopsdesk.module.admin.dto.MenuUpdateDTO;
import com.iopsdesk.module.admin.service.AdminService;
import com.iopsdesk.module.admin.vo.MenuAdminVO;
import com.iopsdesk.module.audit.annotation.AuditLog;
import com.iopsdesk.module.menu.service.MenuPermissionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {

    private final PermissionCacheService permissionCacheService;
    private final ErrorCodeRegistry errorCodeRegistry;
    private final MenuPermissionService menuPermissionService;
    private final AdminService adminService;

    /** 配置变更后主动失效缓存，不能只等 TTL 过期 */
    @PostMapping("/permissions/reload")
    @PreAuthorize("@access.canUse('SYSTEM')")
    @AuditLog(action = "PERMISSION_RELOAD", target = "SYSTEM")
    public ApiResponse<Void> reloadPermissions() {
        clearCaches();
        // 预热菜单缓存
        menuPermissionService.allMenus();
        return ApiResponse.ok();
    }

    @PostMapping("/error-codes/reload")
    @PreAuthorize("@access.canUse('SYSTEM')")
    @AuditLog(action = "ERROR_CODE_RELOAD", target = "SYSTEM")
    public ApiResponse<Void> reloadErrorCodes() {
        errorCodeRegistry.reload();
        return ApiResponse.ok();
    }

    @GetMapping("/menus")
    @PreAuthorize("@access.canUse('SYSTEM')")
    public ApiResponse<List<MenuAdminVO>> listMenus() {
        return ApiResponse.ok(adminService.listMenus());
    }

    @PostMapping("/menus")
    @PreAuthorize("@access.canUse('SYSTEM')")
    @AuditLog(action = "MENU_CREATE", target = "MENU")
    public ApiResponse<Void> createMenu(@Valid @RequestBody MenuCreateDTO dto) {
        adminService.createMenu(dto);
        return ApiResponse.ok();
    }

    @PutMapping("/menus/{menuKey}")
    @PreAuthorize("@access.canUse('SYSTEM')")
    @AuditLog(action = "MENU_PERMISSION_CHANGE", target = "MENU")
    public ApiResponse<Void> updateMenu(@PathVariable String menuKey, @Valid @RequestBody MenuUpdateDTO dto) {
        adminService.updateMenu(menuKey, dto);
        return ApiResponse.ok();
    }

    @DeleteMapping("/menus/{menuKey}")
    @PreAuthorize("@access.canUse('SYSTEM')")
    @AuditLog(action = "MENU_DELETE", target = "MENU")
    public ApiResponse<Void> deleteMenu(@PathVariable String menuKey) {
        adminService.deleteMenu(menuKey);
        return ApiResponse.ok();
    }

    @PostMapping("/routes/sync")
    @PreAuthorize("@access.canUse('SYSTEM')")
    @AuditLog(action = "ROUTE_SYNC", target = "ROUTE")
    public ApiResponse<Integer> syncRoutes(@Valid @RequestBody List<@Valid RouteSyncDTO> routes) {
        return ApiResponse.ok(adminService.syncRoutes(routes));
    }

    // 旧 /user-grants 与 /super-admins 已下线：授权统一走 /admin/access/grants，
    // 由 AccessGrantService 单点校验、审计并失效缓存（避免同一张表两种语义）。

    private void clearCaches() {
        permissionCacheService.invalidateAll();
    }
}