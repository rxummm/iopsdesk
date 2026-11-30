package com.iopsdesk.module.inventory.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.PageQuery;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.inventory.dto.InventoryCreateDTO;
import com.iopsdesk.module.inventory.dto.InventoryUpdateDTO;
import com.iopsdesk.module.inventory.dto.LocationCreateDTO;
import com.iopsdesk.module.inventory.dto.LocationUpdateDTO;
import com.iopsdesk.module.inventory.service.InventoryService;
import com.iopsdesk.module.inventory.vo.InventoryVO;
import com.iopsdesk.module.inventory.vo.LocationVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/inventory")
@RequiredArgsConstructor
@Validated
public class InventoryController {

    private final InventoryService inventoryService;

    @GetMapping
    @PreAuthorize("@access.canView('INVENTORY_QUERY')")
    public ApiResponse<PageResult<InventoryVO>> page(
            @Valid PageQuery pq,
            @RequestParam(required = false) String itemNo,
            @RequestParam(required = false) String warehouse,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(inventoryService.pageInventories(pq, itemNo, warehouse, status));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.canView('INVENTORY_QUERY')")
    public ApiResponse<InventoryVO> get(@PathVariable Long id) {
        return ApiResponse.ok(inventoryService.getInventory(id));
    }

    @PostMapping
    @PreAuthorize("@access.canUse('INVENTORY_MANAGE')")
    public ApiResponse<InventoryVO> create(@Valid @RequestBody InventoryCreateDTO dto) {
        return ApiResponse.ok(inventoryService.createInventory(dto));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@access.canUse('INVENTORY_MANAGE')")
    public ApiResponse<InventoryVO> update(@PathVariable Long id, @Valid @RequestBody InventoryUpdateDTO dto) {
        return ApiResponse.ok(inventoryService.updateInventory(id, dto));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@access.canUse('INVENTORY_MANAGE')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        inventoryService.deleteInventory(id);
        return ApiResponse.ok();
    }

    @GetMapping("/locations")
    @PreAuthorize("@access.canUse('LOCATION')")
    public ApiResponse<PageResult<LocationVO>> pageLocations(
            @Valid PageQuery pq,
            @RequestParam(required = false) String warehouse,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(inventoryService.pageLocations(pq, warehouse, status));
    }

    @GetMapping("/locations/{id}")
    @PreAuthorize("@access.canUse('LOCATION')")
    public ApiResponse<LocationVO> getLocation(@PathVariable Long id) {
        return ApiResponse.ok(inventoryService.getLocation(id));
    }

    @PostMapping("/locations")
    @PreAuthorize("@access.canUse('LOCATION')")
    public ApiResponse<LocationVO> createLocation(@Valid @RequestBody LocationCreateDTO dto) {
        return ApiResponse.ok(inventoryService.createLocation(dto));
    }

    @PutMapping("/locations/{id}")
    @PreAuthorize("@access.canUse('LOCATION')")
    public ApiResponse<LocationVO> updateLocation(@PathVariable Long id, @Valid @RequestBody LocationUpdateDTO dto) {
        return ApiResponse.ok(inventoryService.updateLocation(id, dto));
    }

    @DeleteMapping("/locations/{id}")
    @PreAuthorize("@access.canUse('LOCATION')")
    public ApiResponse<Void> deleteLocation(@PathVariable Long id) {
        inventoryService.deleteLocation(id);
        return ApiResponse.ok();
    }
}
