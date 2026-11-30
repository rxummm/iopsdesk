package com.iopsdesk.module.access.dto;

import lombok.Data;

/** 批准/拒绝的备注。批准可为空，拒绝必填（在 Service 中校验）。 */
@Data
public class DecisionDTO {
    private String note;
}
