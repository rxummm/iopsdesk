package com.iopsdesk.module.notification.vo;

import com.iopsdesk.module.notification.entity.Notification;
import lombok.Data;

import java.time.LocalDateTime;

/** 前端顶栏只需要展示字段，不暴露 USERNAME。 */
@Data
public class NotificationVO {
    private Long id;
    private String title;
    private String content;
    private String type;
    /** 目标路由，前端点击通知时跳转；空表示仅标记已读 */
    private String link;
    private Boolean readFlag;
    private LocalDateTime createTime;

    public static NotificationVO from(Notification notification) {
        NotificationVO vo = new NotificationVO();
        vo.setId(notification.getId());
        vo.setTitle(notification.getTitle());
        vo.setContent(notification.getContent());
        vo.setType(notification.getType());
        vo.setLink(notification.getLink());
        vo.setReadFlag(Boolean.TRUE.equals(notification.getReadFlag()));
        vo.setCreateTime(notification.getCreateTime());
        return vo;
    }
}
