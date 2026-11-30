package com.iopsdesk.module.monitor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("MONITOR_MSG")
public class MonitorMsg {
    @TableId(value = "MSG_ID", type = IdType.AUTO) private Long msgId;
    @TableField("SERVER_NAME") private String serverName;
    @TableField("QUEUE_NAME") private String queueName;
    @TableField("MSG_COUNT") private Integer msgCount;
    @TableField("OLDEST_MSG_MINUTES") private Integer oldestMsgMinutes;
    @TableField("STATUS") private String status;
    @TableField("CREATE_TIME") private LocalDateTime createTime;
}
