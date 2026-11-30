package com.iopsdesk.module.menu.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MenuResponseVO {
    private boolean loggedIn;
    private String username;
    private List<String> groups;
    private boolean superAdmin;
    private List<MenuVO> menus;
    /** 全部菜单键的 level（含 VISIBLE=0 的隐藏权限键），供按钮级鉴权。 */
    private Map<String, Integer> capabilities;
}
