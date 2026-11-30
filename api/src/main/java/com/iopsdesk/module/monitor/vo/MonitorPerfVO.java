package com.iopsdesk.module.monitor.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class MonitorPerfVO {
    private Long perfId;
    private String serverName;
    private String metricName;
    private BigDecimal metricValue;
    private String unit;
    private LocalDateTime sampleTime;
}
