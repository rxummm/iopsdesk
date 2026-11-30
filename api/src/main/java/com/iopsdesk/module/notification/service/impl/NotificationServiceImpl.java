package com.iopsdesk.module.notification.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.notification.entity.Notification;
import com.iopsdesk.module.notification.mapper.NotificationMapper;
import com.iopsdesk.module.notification.service.NotificationService;
import com.iopsdesk.module.notification.service.NotificationStreamService;
import com.iopsdesk.module.notification.vo.NotificationVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private final NotificationMapper notificationMapper;
    private final NotificationStreamService notificationStreamService;

    @Override
    public long create(String username, String title, String content, String type) {
        return create(username, title, content, type, null);
    }

    @Override
    public long create(String username, String title, String content, String type, String link) {
        Notification notification = new Notification();
        notification.setUsername(username);
        notification.setTitle(title);
        notification.setContent(content);
        notification.setType(type);
        notification.setLink(link);
        notification.setReadFlag(false);
        notificationMapper.insert(notification);
        long unread = unreadCount(username);
        // 写入成功后推未读数：前端只更新徽标，列表在打开面板时再拉，避免推送大对象
        notificationStreamService.publishUnread(username, unread);
        return unread;
    }

    @Override
    public PageResult<NotificationVO> list(String username, int page, int size) {
        Page<Notification> result = notificationMapper.selectPage(
                new Page<>(page, size),
                Wrappers.<Notification>lambdaQuery()
                        .eq(Notification::getUsername, username)
                        .orderByDesc(Notification::getCreateTime)
                        .orderByDesc(Notification::getId));

        List<NotificationVO> records = result.getRecords().stream().map(NotificationVO::from).toList();
        return new PageResult<>(records, result.getTotal(), page, size);
    }

    @Override
    public long unreadCount(String username) {
        return notificationMapper.selectCount(
                Wrappers.<Notification>lambdaQuery()
                        .eq(Notification::getUsername, username)
                        .eq(Notification::getReadFlag, false));
    }

    @Override
    public boolean markRead(String username, Long id) {
        // 带 USERNAME 条件，避免通过猜 ID 改别人的通知。
        return notificationMapper.update(null,
                Wrappers.<Notification>lambdaUpdate()
                        .eq(Notification::getId, id)
                        .eq(Notification::getUsername, username)
                        .set(Notification::getReadFlag, true)) > 0;
    }

    @Override
    public int markAllRead(String username) {
        return notificationMapper.update(null,
                Wrappers.<Notification>lambdaUpdate()
                        .eq(Notification::getUsername, username)
                        .eq(Notification::getReadFlag, false)
                        .set(Notification::getReadFlag, true));
    }
}
