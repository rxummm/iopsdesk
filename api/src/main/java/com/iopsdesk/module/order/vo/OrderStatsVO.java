package com.iopsdesk.module.order.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class OrderStatsVO {
    private String status;
    private long count;
    private BigDecimal totalAmount;
}
