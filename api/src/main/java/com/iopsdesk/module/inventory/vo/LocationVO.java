package com.iopsdesk.module.inventory.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class LocationVO {
    private Long locationId;
    private String warehouse;
    private String locationCode;
    private String locationName;
    private BigDecimal capacity;
    private BigDecimal usedQty;
    private String status;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
