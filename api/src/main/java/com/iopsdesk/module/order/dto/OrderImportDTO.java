package com.iopsdesk.module.order.dto;

import cn.idev.excel.annotation.ExcelProperty;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * Excel 导入行。列名与导出模板保持一致。
 */
@Data
public class OrderImportDTO {

    @NotBlank(message = "客户名称不能为空")
    @ExcelProperty("客户名称")
    private String customerName;

    @NotNull(message = "金额不能为空")
    @DecimalMin(value = "0", message = "金额不能为负数")
    @ExcelProperty("金额")
    private BigDecimal amount;

    @NotBlank(message = "状态不能为空")
    @ExcelProperty("状态")
    private String status;

    @ExcelProperty("备注")
    private String remarkHtml;
}
