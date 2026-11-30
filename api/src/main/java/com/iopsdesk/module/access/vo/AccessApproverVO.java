package com.iopsdesk.module.access.vo;

import com.iopsdesk.module.access.entity.AccessApprover;
import lombok.Data;

/** 审批人名单返回体，字段与 {@code AccessManage.vue} 的表格列一致。 */
@Data
public class AccessApproverVO {

    private Long id;
    private String scopeType;
    private String scopeId;
    private String username;
    private Boolean enabled;
    private String remark;

    public static AccessApproverVO from(AccessApprover approver) {
        if (approver == null) {
            return null;
        }
        AccessApproverVO vo = new AccessApproverVO();
        vo.setId(approver.getId());
        vo.setScopeType(approver.getScopeType());
        vo.setScopeId(approver.getScopeId());
        vo.setUsername(approver.getUsername());
        vo.setEnabled(approver.getEnabled());
        vo.setRemark(approver.getRemark());
        return vo;
    }
}
