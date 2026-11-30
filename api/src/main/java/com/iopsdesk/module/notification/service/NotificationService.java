package com.iopsdesk.module.notification.service;

import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.notification.vo.NotificationVO;

public interface NotificationService {

    PageResult<NotificationVO> list(String username, int page, int size);

    /** 新建一条通知并推送未读数；返回该用户当前未读数。 */
    long create(String username, String title, String content, String type);

    /** 带目标路由的通知（N-13），link 为空时行为等同于四参数版本。 */
    long create(String username, String title, String content, String type, String link);

    long unreadCount(String username);

    boolean markRead(String username, Long id);

    int markAllRead(String username);
}
