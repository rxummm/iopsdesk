package com.iopsdesk.module.monitor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("MONITOR_SYS")
public class MonitorSys {
    @TableId(value = "SYS_ID", type = IdType.AUTO) private Long sysId;
    @TableField("SERVER_NAME") private String serverName;
    @TableField("SYS_STATUS") private String sysStatus;
    @TableField("ACTIVE_JOBS") private Integer activeJobs;
    @TableField("DISK_USED_PERCENT") private BigDecimal diskUsedPercent;
    @TableField("MEM_USED_PERCENT") private BigDecimal memUsedPercent;
    @TableField("COLLECT_TIME") private LocalDateTime collectTime;
}
