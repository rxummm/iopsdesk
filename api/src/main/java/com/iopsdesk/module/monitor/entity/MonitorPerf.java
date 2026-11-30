package com.iopsdesk.module.monitor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("MONITOR_PERF")
public class MonitorPerf {
    @TableId(value = "PERF_ID", type = IdType.AUTO) private Long perfId;
    @TableField("SERVER_NAME") private String serverName;
    @TableField("METRIC_NAME") private String metricName;
    @TableField("METRIC_VALUE") private BigDecimal metricValue;
    @TableField("UNIT") private String unit;
    @TableField("SAMPLE_TIME") private LocalDateTime sampleTime;
}
