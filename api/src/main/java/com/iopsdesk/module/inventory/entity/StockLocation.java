package com.iopsdesk.module.inventory.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("STOCK_LOCATION")
public class StockLocation {

    @TableId(value = "LOCATION_ID", type = IdType.AUTO)
    private Long locationId;

    @TableField("WAREHOUSE") private String warehouse;
    @TableField("LOCATION_CODE") private String locationCode;
    @TableField("LOCATION_NAME") private String locationName;
    @TableField("CAPACITY") private BigDecimal capacity;
    @TableField("USED_QTY") private BigDecimal usedQty;
    @TableField("STATUS") private String status;

    @Version
    @TableField("VERSION") private Integer version;

    @TableField(value = "CREATE_TIME", fill = FieldFill.INSERT)
    private LocalDateTime createTime;
    @TableField(value = "UPDATE_TIME", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
