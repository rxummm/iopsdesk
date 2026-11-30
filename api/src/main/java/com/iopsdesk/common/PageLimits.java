package com.iopsdesk.common;

/**
 * 全局分页上限（2026-11-30）。
 *
 * <p>规则：结果集 ≤ {@link #MAX_PAGE_SIZE} 时前端一次拿全量并隐藏分页条；
 * 超过时按每页 1000 条服务端分页，点下一页/重新查询才发新请求。
 * 后端校验、MyBatis-Plus 拦截器与各接口私有上限统一引用本常量，避免口径分裂。
 */
public final class PageLimits {

    public static final int MAX_PAGE_SIZE = 1000;

    private PageLimits() {
    }
}
