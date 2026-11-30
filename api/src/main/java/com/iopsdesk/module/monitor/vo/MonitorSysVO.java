package com.iopsdesk.module.monitor.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class MonitorSysVO {
    private Long sysId;
    private String serverName;
    private String sysStatus;
    private Integer activeJobs;
    private BigDecimal diskUsedPercent;
    private BigDecimal memUsedPercent;
    private LocalDateTime collectTime;
}
