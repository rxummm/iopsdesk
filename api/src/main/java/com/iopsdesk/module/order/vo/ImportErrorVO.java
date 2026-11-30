package com.iopsdesk.module.order.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImportErrorVO {
    /** Excel 行号（含表头，首条数据为第 2 行） */
    private int row;
    private String message;
}
