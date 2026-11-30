package com.iopsdesk.common;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record PageQuery(
        @Min(value = 1, message = "page 必须大于等于 1") Integer page,
        @Min(value = 1, message = "size 必须大于等于 1")
        @Max(value = PageLimits.MAX_PAGE_SIZE, message = "size 不能超过 1000") Integer size
) {
    public int pageValue() {
        return page == null ? 1 : page;
    }

    public int sizeValue() {
        return size == null ? 10 : size;
    }
}
