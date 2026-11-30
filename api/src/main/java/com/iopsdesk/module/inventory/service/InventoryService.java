package com.iopsdesk.module.inventory.service;

import com.iopsdesk.common.PageQuery;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.inventory.dto.InventoryCreateDTO;
import com.iopsdesk.module.inventory.dto.InventoryUpdateDTO;
import com.iopsdesk.module.inventory.dto.LocationCreateDTO;
import com.iopsdesk.module.inventory.dto.LocationUpdateDTO;
import com.iopsdesk.module.inventory.vo.InventoryVO;
import com.iopsdesk.module.inventory.vo.LocationVO;

public interface InventoryService {
    PageResult<InventoryVO> pageInventories(PageQuery pq, String itemNo, String warehouse, String status);

    InventoryVO getInventory(Long id);

    InventoryVO createInventory(InventoryCreateDTO dto);

    InventoryVO updateInventory(Long id, InventoryUpdateDTO dto);

    void deleteInventory(Long id);

    PageResult<LocationVO> pageLocations(PageQuery pq, String warehouse, String status);

    LocationVO getLocation(Long id);

    LocationVO createLocation(LocationCreateDTO dto);

    LocationVO updateLocation(Long id, LocationUpdateDTO dto);

    void deleteLocation(Long id);
}
