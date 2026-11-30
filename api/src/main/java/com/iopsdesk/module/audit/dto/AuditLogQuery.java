package com.iopsdesk.module.audit.dto;

import com.iopsdesk.common.PageLimits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * 审计日志查询条件（只读）。
 * <p>
 * 时间边界用 ISO-8601 字符串（前端 el-date-picker 的 value-format=YYYY-MM-DDTHH:mm:ss），
 * 由 Service 自行解析：格式错误时给 400，而不是让绑定层抛 500。
 * 两个端点都可省略，省略即该侧不限。
 * <p>
 * 审计表全局集中，SERVER 只是筛选维度之一，不受当前 LPAR 影响。
 */
public record AuditLogQuery(
        @Size(max = 128, message = "用户名不能超过 128 字符") String username,
        @Size(max = 64, message = "动作不能超过 64 字符") String action,
        @Size(max = 32, message = "LPAR 不能超过 32 字符") String server,
        @Size(max = 64, message = "traceId 不能超过 64 字符") String traceId,
        @Size(max = 32, message = "开始时间不能超过 32 字符") String from,
        @Size(max = 32, message = "结束时间不能超过 32 字符") String to,
        @Min(value = 1, message = "page 必须大于等于 1") Integer page,
        @Min(value = 1, message = "size 必须大于等于 1")
        @Max(value = PageLimits.MAX_PAGE_SIZE, message = "size 不能超过 1000") Integer size) {

    public int pageValue() {
        return page == null ? 1 : page;
    }

    /** 审计量比业务表大，默认一页 20 条。 */
    public int sizeValue() {
        return size == null ? 20 : size;
    }
}
