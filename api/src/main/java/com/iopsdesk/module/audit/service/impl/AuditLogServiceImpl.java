package com.iopsdesk.module.audit.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.audit.dto.AuditLogQuery;
import com.iopsdesk.module.audit.entity.AuditLog;
import com.iopsdesk.module.audit.mapper.AuditLogMapper;
import com.iopsdesk.module.audit.service.AuditLogService;
import com.iopsdesk.module.audit.vo.AuditLogVO;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

/**
 * 审计日志异步落库，避免拖慢主业务。线程池的 TaskDecorator 会传递 traceId / 用户 / 数据源上下文。
 */
@Service
@RequiredArgsConstructor
public class AuditLogServiceImpl implements AuditLogService {

    private final AuditLogMapper auditLogMapper;

    @Async
    @Override
    public void record(String traceId, String username, String action, String target,
                       String ip, String result, String detail) {
        record(traceId, username, action, target, ip, result, detail, null);
    }

    @Async
    @Override
    public void record(String traceId, String username, String action, String target,
                       String ip, String result, String detail, String server) {
        AuditLog log = new AuditLog();
        log.setTraceId(traceId);
        log.setUsername(username);
        log.setAction(action);
        log.setTarget(target);
        // 显式传入优先（例如登录发生在请求上下文的默认库之前），否则用异步线程传递过来的 LPAR
        log.setServer(server != null && !server.isBlank() ? server : ServerContextHolder.get());
        log.setIp(ip);
        log.setResult(result);
        log.setDetail(detail);
        auditLogMapper.insert(log);
    }

    /**
     * 只读查询。注意不要加 @Async：这里要同步返回结果。
     * <p>
     * 审计表是全局表（含 SERVER 列），查询不按当前 LPAR 过滤——要查“某人在哪台机器做过什么”，
     * 恰恰需要跨 LPAR 看。
     */
    @Override
    public PageResult<AuditLogVO> query(AuditLogQuery query) {
        String username = TextNormalizer.upper(query.username());
        String action = TextNormalizer.upper(query.action());
        String server = TextNormalizer.upper(query.server());
        String traceId = TextNormalizer.trimToNull(query.traceId());
        LocalDateTime from = parseBoundary(query.from(), "from");
        LocalDateTime to = parseBoundary(query.to(), "to");
        LambdaQueryWrapper<AuditLog> qw = new LambdaQueryWrapper<AuditLog>()
                // 用户名/动作/traceId 用模糊匹配：运维手里往往只有一个片段或复制的 traceId
                .like(username != null, AuditLog::getUsername, username)
                .like(action != null, AuditLog::getAction, action)
                .eq(server != null, AuditLog::getServer, server)
                .like(traceId != null, AuditLog::getTraceId, traceId)
                .ge(from != null, AuditLog::getCreateTime, from)
                .le(to != null, AuditLog::getCreateTime, to)
                // 固定排序：审计量大，无 ORDER BY 的 LIMIT 分页会重复/漏行
                .orderByDesc(AuditLog::getCreateTime)
                .orderByDesc(AuditLog::getId);

        Page<AuditLog> page = new Page<>(query.pageValue(), query.sizeValue());
        IPage<AuditLog> result = auditLogMapper.selectPage(page, qw);
        return new PageResult<>(result.getRecords().stream().map(AuditLogVO::from).toList(),
                result.getTotal(), query.pageValue(), query.sizeValue());
    }

    /** 只接受 ISO-8601 日期时间；格式错误给 400，避免非法输入落到 SQL 或抛 500。 */
    private LocalDateTime parseBoundary(String value, String field) {
        String text = TextNormalizer.trimToNull(value);
        if (text == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    field + " 格式应为 ISO-8601，例如 2026-11-29T00:00:00");
        }
    }
}
