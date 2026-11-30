package com.iopsdesk.module.access.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 申请单视图：带当前 level 与封禁提示，供申请人/审批人界面渲染。 */
@Data
public class AccessRequestVO {
    private Long id;
    private String username;
    private String menuKey;
    private String reason;
    private Integer expireDays;
    private String status;
    private String approver;
    private String approveNote;
    private Long grantId;
    private LocalDateTime createTime;
    private LocalDateTime decideTime;

    /** 申请人当前对该菜单的 level：0/1/2 */
    private Integer level;
    /** 申请人是否被显式封禁（个人 CAP=NONE）——批准会解除封禁，界面需高亮 */
    private boolean banned;
    /** primary（归属组审批人）/ fallback（ZONE/ALL 兜底） */
    private String scope;
}
