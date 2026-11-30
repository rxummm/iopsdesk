package com.iopsdesk.module.order.dto;

import com.iopsdesk.common.PageLimits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * 订单分页查询。
 * <p>
 * 前端 Orders.vue 通过 useTablePage 发送 customerName/status，
 * 必须在这里显式声明并下推到 SQL，否则筛选会被 Spring 静默忽略。
 */
public record OrderPageQuery(
        @Min(value = 1, message = "page 必须大于等于 1") Integer page,
        @Min(value = 1, message = "size 必须大于等于 1")
        @Max(value = PageLimits.MAX_PAGE_SIZE, message = "size 不能超过 1000") Integer size,
        @Size(max = 100, message = "客户名称不能超过 100 字符") String customerName,
        @Size(max = 32, message = "状态不能超过 32 字符") String status) {

    public int pageValue() {
        return page == null ? 1 : page;
    }

    public int sizeValue() {
        return size == null ? 10 : size;
    }
}
