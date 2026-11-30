package com.iopsdesk.module.audit.vo;

import com.iopsdesk.module.audit.entity.AuditLog;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审计日志返回体。审计行一旦写入就不再修改，这里只做字段映射，不暴露实体。
 */
@Data
public class AuditLogVO {

    private Long id;
    private String traceId;
    private String username;
    private String action;
    private String target;
    /** 审计发生时的 LPAR；为空表示发生在控制面/登录前 */
    private String server;
    private String ip;
    private String result;
    private String detail;
    private LocalDateTime createTime;

    public static AuditLogVO from(AuditLog log) {
        if (log == null) {
            return null;
        }
        AuditLogVO vo = new AuditLogVO();
        vo.setId(log.getId());
        vo.setTraceId(log.getTraceId());
        vo.setUsername(log.getUsername());
        vo.setAction(log.getAction());
        vo.setTarget(log.getTarget());
        vo.setServer(log.getServer());
        vo.setIp(log.getIp());
        vo.setResult(log.getResult());
        vo.setDetail(log.getDetail());
        vo.setCreateTime(log.getCreateTime());
        return vo;
    }
}
