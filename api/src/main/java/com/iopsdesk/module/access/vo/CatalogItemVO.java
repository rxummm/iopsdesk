package com.iopsdesk.module.access.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 申请目录项：只来自 ZONE='WORK'，运维区物理上不出现（设计 §4.2）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CatalogItemVO {
    private String menuKey;
    private String menuName;
    private String zone;
    private String ownerGroup;
    private Integer level;
}
