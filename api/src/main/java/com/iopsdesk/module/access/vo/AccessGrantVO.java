package com.iopsdesk.module.access.vo;

import com.iopsdesk.module.access.entity.AccessGrant;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 授权项返回体。字段名与 {@code PermissionManage.vue} / {@code AccessManage.vue} 保持一致，
 * 只是把实体从接口层替换掉，前端无需改动。
 */
@Data
public class AccessGrantVO {

    private Long id;
    private String subjectType;
    private String subjectId;
    private String menuKey;
    private String cap;
    private String source;
    private String status;
    private String reason;
    private String requestedBy;
    private String approvedBy;
    private LocalDateTime effectiveFrom;
    private LocalDateTime expireAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public static AccessGrantVO from(AccessGrant grant) {
        if (grant == null) {
            return null;
        }
        AccessGrantVO vo = new AccessGrantVO();
        vo.setId(grant.getId());
        vo.setSubjectType(grant.getSubjectType());
        vo.setSubjectId(grant.getSubjectId());
        vo.setMenuKey(grant.getMenuKey());
        vo.setCap(grant.getCap());
        vo.setSource(grant.getSource());
        vo.setStatus(grant.getStatus());
        vo.setReason(grant.getReason());
        vo.setRequestedBy(grant.getRequestedBy());
        vo.setApprovedBy(grant.getApprovedBy());
        vo.setEffectiveFrom(grant.getEffectiveFrom());
        vo.setExpireAt(grant.getExpireAt());
        vo.setCreateTime(grant.getCreateTime());
        vo.setUpdateTime(grant.getUpdateTime());
        return vo;
    }
}
