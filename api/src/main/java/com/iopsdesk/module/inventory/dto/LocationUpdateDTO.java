package com.iopsdesk.module.inventory.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class LocationUpdateDTO {
    @NotBlank private String warehouse;
    @NotBlank private String locationCode;
    private String locationName;
    @DecimalMin("0") private BigDecimal capacity;
    @DecimalMin("0") private BigDecimal usedQty;
    private String status;
    @NotNull private Integer version;
}
