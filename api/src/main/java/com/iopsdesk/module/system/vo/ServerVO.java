package com.iopsdesk.module.system.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ServerVO {
    /** 当前请求实际路由到的 LPAR */
    private String current;
    /** 登录时选择的 LPAR；切回这里永远放行（不校验目标机用户状态，防止卡死） */
    private String loginServer;
    /** 全部 LPAR */
    private List<String> servers;
    /** 下拉框可选项 = 全部 LPAR（能否进入由切换时的用户状态校验决定） */
    private List<String> switchable;
    /** true = 当前用 MySQL 模拟，false = 真实 AS400 */
    private boolean fakeMode;
    /** 是否允许尝试切换（登录即 true，切换准入看目标 LPAR 上用户是否存在且启用） */
    private boolean canSwitch;
}