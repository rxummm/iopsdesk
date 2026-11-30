package com.iopsdesk.module.order.vo;

import cn.idev.excel.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderExcelVO {

    @ExcelProperty("订单ID")
    private Long orderId;

    @ExcelProperty("客户名称")
    private String customerName;

    @ExcelProperty("金额")
    private BigDecimal amount;

    @ExcelProperty("状态")
    private String status;

    @ExcelProperty("备注")
    private String remarkHtml;

    @ExcelProperty("版本号")
    private Integer version;

    @ExcelProperty("创建时间")
    private LocalDateTime createTime;
}
