package com.iopsdesk.module.monitor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("MONITOR_JOB")
public class MonitorJob {
    @TableId(value = "JOB_ID", type = IdType.AUTO) private Long jobId;
    @TableField("SERVER_NAME") private String serverName;
    @TableField("JOB_NAME") private String jobName;
    @TableField("JOB_STATUS") private String jobStatus;
    @TableField("ELAPSED_SECONDS") private Integer elapsedSeconds;
    @TableField("CPU_PERCENT") private BigDecimal cpuPercent;
    @TableField("CREATE_TIME") private LocalDateTime createTime;
}
