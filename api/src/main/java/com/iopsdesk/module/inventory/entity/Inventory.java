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
@TableName("INVENTORY")
public class Inventory {

    @TableId(value = "INVENTORY_ID", type = IdType.AUTO)
    private Long inventoryId;

    @TableField("ITEM_NO") private String itemNo;
    @TableField("ITEM_NAME") private String itemName;
    @TableField("WAREHOUSE") private String warehouse;
    @TableField("LOCATION_CODE") private String locationCode;
    @TableField("QTY") private BigDecimal qty;
    @TableField("UNIT") private String unit;
    @TableField("SAFETY_QTY") private BigDecimal safetyQty;
    @TableField("STATUS") private String status;

    @Version
    @TableField("VERSION") private Integer version;

    @TableField(value = "CREATE_TIME", fill = FieldFill.INSERT)
    private LocalDateTime createTime;
    @TableField(value = "UPDATE_TIME", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
