package com.iopsdesk.module.order.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class OrderVO {
    private Long orderId;
    private String customerName;
    private BigDecimal amount;
    private String status;
    private String remarkHtml;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
