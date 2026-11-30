package com.iopsdesk.module.inventory.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class InventoryUpdateDTO {
    @NotBlank private String itemNo;
    @NotBlank private String itemName;
    @NotBlank private String warehouse;
    private String locationCode;
    @NotNull @DecimalMin("0") private BigDecimal qty;
    private String unit;
    @DecimalMin("0") private BigDecimal safetyQty;
    private String status;
    @NotNull private Integer version;
}
