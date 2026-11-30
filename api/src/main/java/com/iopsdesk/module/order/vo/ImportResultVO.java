package com.iopsdesk.module.order.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImportResultVO {
    private int total;
    private int success;
    private List<ImportErrorVO> errors = new ArrayList<>();
}
