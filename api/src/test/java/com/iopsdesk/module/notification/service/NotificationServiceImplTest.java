package com.iopsdesk.module.notification.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.common.PageResult;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import com.iopsdesk.module.notification.entity.Notification;
import com.iopsdesk.module.notification.mapper.NotificationMapper;
import com.iopsdesk.module.notification.service.impl.NotificationServiceImpl;
import com.iopsdesk.module.notification.vo.NotificationVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 通知读接口的核心行为：分页映射、已读批量更新、未读数、越权更新返回 false。
 * SQL 中强制带 USERNAME，因此“不能改别人的通知”由受影响行数为 0 体现。
 */
@SuppressWarnings({"unchecked", "rawtypes"})
class NotificationServiceImplTest {

    private NotificationMapper mapper;
    private NotificationStreamService streamService;
    private NotificationServiceImpl service;

    /** Lambda 条件需要 TableInfo 缓存，生产由 Mapper 扫描建立，单测里手动初始化一次 */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "notification-test");
        assistant.setCurrentNamespace("notification-test");
        TableInfoHelper.initTableInfo(assistant, Notification.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(NotificationMapper.class);
        streamService = mock(NotificationStreamService.class);
        service = new NotificationServiceImpl(mapper, streamService);
    }

    @Test
    void listMapsPageAndReadFlag() {
        Notification unread = notification(1L, "欢迎", false);
        Notification read = notification(2L, "权限模型提醒", true);

        doAnswer(invocation -> {
            Page<Notification> page = invocation.getArgument(0);
            page.setRecords(List.of(unread, read));
            page.setTotal(2);
            return page;
        }).when(mapper).selectPage(any(Page.class), any());

        PageResult<NotificationVO> result = service.list("SALES1", 1, 10);

        assertEquals(2, result.getTotal());
        assertEquals(1, result.getPage());
        assertEquals(10, result.getSize());
        assertEquals("欢迎", result.getRecords().get(0).getTitle());
        assertFalse(result.getRecords().get(0).getReadFlag());
        assertTrue(result.getRecords().get(1).getReadFlag());
    }

    @Test
    void markReadReturnsFalseWhenRowBelongsToAnotherUser() {
        when(mapper.update(isNull(), any())).thenReturn(0);

        assertFalse(service.markRead("ITADMIN", 99L));
    }

    @Test
    void markReadReturnsTrueWhenUpdated() {
        when(mapper.update(isNull(), any())).thenReturn(1);

        assertTrue(service.markRead("SALES1", 1L));
    }

    @Test
    void markAllReadReturnsUpdatedCountAndIsIdempotent() {
        when(mapper.update(isNull(), any())).thenReturn(2, 0);

        assertEquals(2, service.markAllRead("SALES1"));
        assertEquals(0, service.markAllRead("SALES1"));
        verify(mapper, org.mockito.Mockito.times(2)).update(isNull(), any());
    }

    /** 写入 → 重新统计未读 → 推送未读数（SSE 只送徽标，不送整个列表）。 */
    @Test
    void createPersistsAndPublishesUnreadCount() {
        when(mapper.selectCount(any())).thenReturn(4L);

        long unread = service.create("INV1", "新的权限申请", "INV1 申请 ORDER 权限", "INFO");

        assertEquals(4L, unread);
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(mapper).insert(captor.capture());
        assertEquals("INV1", captor.getValue().getUsername());
        assertEquals("INFO", captor.getValue().getType());
        assertFalse(captor.getValue().getReadFlag(), "新通知默认未读");
        verify(streamService).publishUnread("INV1", 4L);
    }

    @Test
    void unreadCountDelegatesToMapper() {
        when(mapper.selectCount(any())).thenReturn(3L);

        assertEquals(3L, service.unreadCount("FIN1"));
    }

    private Notification notification(Long id, String title, boolean read) {
        Notification notification = new Notification();
        notification.setId(id);
        notification.setUsername("SALES1");
        notification.setTitle(title);
        notification.setContent("content");
        notification.setType("INFO");
        notification.setReadFlag(read);
        notification.setCreateTime(LocalDateTime.of(2026, 11, 29, 1, 32));
        return notification;
    }
}
