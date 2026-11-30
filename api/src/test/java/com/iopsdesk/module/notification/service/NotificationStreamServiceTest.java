package com.iopsdesk.module.notification.service;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** SSE 通道：多标签页各自一条连接；没有在线连接时推送是静默的。 */
class NotificationStreamServiceTest {

    private final NotificationStreamService service = new NotificationStreamService();

    @Test
    void keepsOneConnectionPerTab() {
        SseEmitter first = service.subscribe("INV1");
        SseEmitter second = service.subscribe("INV1");

        assertNotNull(first);
        assertNotNull(second);
        assertEquals(2, service.connectionCount("INV1"));
        assertEquals(0, service.connectionCount("INV2"), "连接按用户名隔离");
    }

    @Test
    void publishingToOfflineUserIsANoOp() {
        assertDoesNotThrow(() -> service.publishUnread("NOBODY", 3));
    }

    @Test
    void heartbeatSurvivesWithoutConnections() {
        assertDoesNotThrow(() -> service.heartbeat());
    }

    @Test
    void publishDoesNotThrowWhenClientAlreadyGone() {
        service.subscribe("INV1");
        // 客户端断开后 send 会抛 IOException，服务内部必须吞掉并清理，不能影响业务写入
        assertDoesNotThrow(() -> service.publishUnread("INV1", 1));
        service.heartbeat();
    }
}
