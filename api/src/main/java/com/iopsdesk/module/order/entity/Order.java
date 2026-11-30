package com.iopsdesk.module.order.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("ORDERS")
public class Order {

    @TableId(value = "ORDER_ID", type = IdType.AUTO)
    private Long orderId;

    @TableField("CUSTOMER_NAME")
    private String customerName;

    @TableField("AMOUNT")
    private BigDecimal amount;

    @TableField("STATUS")
    private String status;

    /**
     * 富文本允许被清空：默认的 NOT_NULL 更新策略会跳过 null 字段，
     * 导致"清空备注"在库里保留旧内容（B-22）。PUT 更新是全量覆盖语义，这里显式更新该列。
     */
    @TableField(value = "REMARK_HTML", updateStrategy = FieldStrategy.ALWAYS)
    private String remarkHtml;

    @Version
    @TableField("VERSION")
    private Integer version;

    @TableField(value = "CREATE_TIME", fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(value = "UPDATE_TIME", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}