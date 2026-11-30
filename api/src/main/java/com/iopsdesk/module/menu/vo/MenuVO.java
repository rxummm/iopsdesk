package com.iopsdesk.module.menu.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MenuVO {
    private String menuKey;
    private String menuName;
    /** PUBLIC / WORK / OPS，结构分区（前端唯一结构判断依据） */
    private String zone;
    /** 0=隐藏，1=可见需授权，2=可用（设计 §3.1） */
    private Integer level;
    private Integer sortOrder;
    /** level==2 */
    private boolean canAccess;
    /** NO_PERMISSION / null */
    private String reason;
    private String parentKey;
    /** DIR / MENU */
    private String menuType;
    private String routeName;
    /** 菜单配置的前端路由 path（优先于 routeName 解析；未配置为 null） */
    private String path;
    private String icon;
    private List<MenuVO> children = new ArrayList<>();
}