package com.iopsdesk.module.monitor.vo;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class MonitorMsgVO {
    private Long msgId;
    private String serverName;
    private String queueName;
    private Integer msgCount;
    private Integer oldestMsgMinutes;
    private String status;
    private LocalDateTime createTime;
}
