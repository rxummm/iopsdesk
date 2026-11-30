package com.iopsdesk.module.inventory.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.PageQuery;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.inventory.dto.InventoryCreateDTO;
import com.iopsdesk.module.inventory.dto.InventoryUpdateDTO;
import com.iopsdesk.module.inventory.dto.LocationCreateDTO;
import com.iopsdesk.module.inventory.dto.LocationUpdateDTO;
import com.iopsdesk.module.inventory.entity.Inventory;
import com.iopsdesk.module.inventory.entity.StockLocation;
import com.iopsdesk.module.inventory.mapper.InventoryMapper;
import com.iopsdesk.module.inventory.mapper.StockLocationMapper;
import com.iopsdesk.module.inventory.service.InventoryService;
import com.iopsdesk.module.inventory.vo.InventoryVO;
import com.iopsdesk.module.inventory.vo.LocationVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class InventoryServiceImpl implements InventoryService {

    private final InventoryMapper inventoryMapper;
    private final StockLocationMapper locationMapper;

    @Override
    public PageResult<InventoryVO> pageInventories(PageQuery pq, String itemNo, String warehouse, String status) {
        LambdaQueryWrapper<Inventory> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(itemNo != null && !itemNo.isBlank(), Inventory::getItemNo, itemNo)
                .like(warehouse != null && !warehouse.isBlank(), Inventory::getWarehouse, warehouse)
                .eq(status != null && !status.isBlank(), Inventory::getStatus, status)
                .orderByAsc(Inventory::getItemNo);
        IPage<Inventory> result = inventoryMapper.selectPage(new Page<>(pq.pageValue(), pq.sizeValue()), wrapper);
        return new PageResult<>(result.getRecords().stream().map(this::toVO).toList(),
                result.getTotal(), pq.pageValue(), pq.sizeValue());
    }

    @Override
    public InventoryVO getInventory(Long id) {
        Inventory entity = inventoryMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND, "库存记录不存在");
        }
        return toVO(entity);
    }

    @Override
    public InventoryVO createInventory(InventoryCreateDTO dto) {
        Inventory entity = new Inventory();
        entity.setItemNo(dto.getItemNo());
        entity.setItemName(dto.getItemName());
        entity.setWarehouse(dto.getWarehouse());
        entity.setLocationCode(dto.getLocationCode());
        entity.setQty(dto.getQty());
        entity.setUnit(dto.getUnit() == null ? "EA" : dto.getUnit());
        entity.setSafetyQty(dto.getSafetyQty());
        entity.setStatus(dto.getStatus() == null ? "NORMAL" : dto.getStatus());
        inventoryMapper.insert(entity);
        return toVO(inventoryMapper.selectById(entity.getInventoryId()));
    }

    @Override
    public InventoryVO updateInventory(Long id, InventoryUpdateDTO dto) {
        if (inventoryMapper.selectById(id) == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND, "库存记录不存在");
        }
        Inventory entity = new Inventory();
        entity.setInventoryId(id);
        entity.setItemNo(dto.getItemNo());
        entity.setItemName(dto.getItemName());
        entity.setWarehouse(dto.getWarehouse());
        entity.setLocationCode(dto.getLocationCode());
        entity.setQty(dto.getQty());
        entity.setUnit(dto.getUnit());
        entity.setSafetyQty(dto.getSafetyQty());
        entity.setStatus(dto.getStatus());
        entity.setVersion(dto.getVersion());
        if (inventoryMapper.updateById(entity) == 0) {
            throw new BusinessException(ErrorCode.ORDER_VERSION_CONFLICT);
        }
        return toVO(inventoryMapper.selectById(id));
    }

    @Override
    public void deleteInventory(Long id) {
        // 与订单删除保持一致：记录不存在要明确报错，不能静默返回成功（B-23）
        if (inventoryMapper.selectById(id) == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND, "库存记录不存在或已被删除");
        }
        inventoryMapper.deleteById(id);
    }

    @Override
    public PageResult<LocationVO> pageLocations(PageQuery pq, String warehouse, String status) {
        LambdaQueryWrapper<StockLocation> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(warehouse != null && !warehouse.isBlank(), StockLocation::getWarehouse, warehouse)
                .eq(status != null && !status.isBlank(), StockLocation::getStatus, status)
                .orderByAsc(StockLocation::getLocationCode);
        IPage<StockLocation> result = locationMapper.selectPage(new Page<>(pq.pageValue(), pq.sizeValue()), wrapper);
        return new PageResult<>(result.getRecords().stream().map(this::toVO).toList(),
                result.getTotal(), pq.pageValue(), pq.sizeValue());
    }

    @Override
    public LocationVO getLocation(Long id) {
        StockLocation entity = locationMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND, "库位不存在");
        }
        return toVO(entity);
    }

    @Override
    public LocationVO createLocation(LocationCreateDTO dto) {
        StockLocation entity = new StockLocation();
        entity.setWarehouse(dto.getWarehouse());
        entity.setLocationCode(dto.getLocationCode());
        entity.setLocationName(dto.getLocationName());
        entity.setCapacity(dto.getCapacity());
        entity.setUsedQty(dto.getUsedQty());
        entity.setStatus(dto.getStatus() == null ? "ENABLED" : dto.getStatus());
        locationMapper.insert(entity);
        return toVO(locationMapper.selectById(entity.getLocationId()));
    }

    @Override
    public LocationVO updateLocation(Long id, LocationUpdateDTO dto) {
        if (locationMapper.selectById(id) == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND, "库位不存在");
        }
        StockLocation entity = new StockLocation();
        entity.setLocationId(id);
        entity.setWarehouse(dto.getWarehouse());
        entity.setLocationCode(dto.getLocationCode());
        entity.setLocationName(dto.getLocationName());
        entity.setCapacity(dto.getCapacity());
        entity.setUsedQty(dto.getUsedQty());
        entity.setStatus(dto.getStatus());
        entity.setVersion(dto.getVersion());
        if (locationMapper.updateById(entity) == 0) {
            throw new BusinessException(ErrorCode.ORDER_VERSION_CONFLICT);
        }
        return toVO(locationMapper.selectById(id));
    }

    @Override
    public void deleteLocation(Long id) {
        // 与订单删除保持一致：记录不存在要明确报错，不能静默返回成功（B-23）
        if (locationMapper.selectById(id) == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND, "库位不存在或已被删除");
        }
        locationMapper.deleteById(id);
    }

    private InventoryVO toVO(Inventory e) {
        InventoryVO vo = new InventoryVO();
        vo.setInventoryId(e.getInventoryId());
        vo.setItemNo(e.getItemNo());
        vo.setItemName(e.getItemName());
        vo.setWarehouse(e.getWarehouse());
        vo.setLocationCode(e.getLocationCode());
        vo.setQty(e.getQty());
        vo.setUnit(e.getUnit());
        vo.setSafetyQty(e.getSafetyQty());
        vo.setStatus(e.getStatus());
        vo.setVersion(e.getVersion());
        vo.setCreateTime(e.getCreateTime());
        vo.setUpdateTime(e.getUpdateTime());
        return vo;
    }

    private LocationVO toVO(StockLocation e) {
        LocationVO vo = new LocationVO();
        vo.setLocationId(e.getLocationId());
        vo.setWarehouse(e.getWarehouse());
        vo.setLocationCode(e.getLocationCode());
        vo.setLocationName(e.getLocationName());
        vo.setCapacity(e.getCapacity());
        vo.setUsedQty(e.getUsedQty());
        vo.setStatus(e.getStatus());
        vo.setVersion(e.getVersion());
        vo.setCreateTime(e.getCreateTime());
        vo.setUpdateTime(e.getUpdateTime());
        return vo;
    }
}