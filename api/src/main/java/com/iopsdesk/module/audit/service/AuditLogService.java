package com.iopsdesk.module.audit.service;

import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.audit.dto.AuditLogQuery;
import com.iopsdesk.module.audit.vo.AuditLogVO;

public interface AuditLogService {
    void record(String traceId, String username, String action, String target,
                String ip, String result, String detail);

    /**
     * 指定 LPAR 的审计写入。AUDIT_LOG 全局集中，SERVER 列用于区分“发生在哪台机器上”。
     * server 为 null 时回落到当前请求上下文（异步线程由 TaskDecorator 传递）。
     */
    void record(String traceId, String username, String action, String target,
                String ip, String result, String detail, String server);

    /** 只读查询：按用户/动作/LPAR/时间范围/traceId 过滤，固定“时间倒序 + ID 倒序”。 */
    PageResult<AuditLogVO> query(AuditLogQuery query);
}