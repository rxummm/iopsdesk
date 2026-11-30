package com.iopsdesk.module.inventory.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class InventoryVO {
    private Long inventoryId;
    private String itemNo;
    private String itemName;
    private String warehouse;
    private String locationCode;
    private BigDecimal qty;
    private String unit;
    private BigDecimal safetyQty;
    private String status;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
