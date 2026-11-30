package com.iopsdesk.module.order.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class OrderCreateDTO {

    @NotBlank(message = "客户名称不能为空")
    @Size(max = 100, message = "客户名称不能超过 100 字符")
    private String customerName;

    @NotNull(message = "金额不能为空")
    @DecimalMin(value = "0", message = "金额不能为负数")
    private BigDecimal amount;

    @NotBlank(message = "状态不能为空")
    @Size(max = 32, message = "状态不能超过 32 字符")
    private String status;

    /** 富文本，服务端入库前必须经过 jsoup 白名单 sanitize */
    private String remarkHtml;
}
