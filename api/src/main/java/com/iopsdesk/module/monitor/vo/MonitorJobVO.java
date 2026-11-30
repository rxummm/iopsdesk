package com.iopsdesk.module.monitor.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class MonitorJobVO {
    private Long jobId;
    private String serverName;
    private String jobName;
    private String jobStatus;
    private Integer elapsedSeconds;
    private BigDecimal cpuPercent;
    private LocalDateTime createTime;
}
