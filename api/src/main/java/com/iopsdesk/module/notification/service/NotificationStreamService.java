package com.iopsdesk.module.notification.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 通知的 SSE 通道：每个用户可以有多个连接（多标签页 / 多设备）。
 * <p>
 * 选择 SSE 而不是 WebSocket：通知是单向推送，SSE 走普通 HTTP、Cookie 认证直接可用，
 * 前端用 EventSource 自带断线重连，不需要握手/心跳协议。
 * <p>
 * <b>已知边界</b>：连接是进程内状态，多实例部署时只推给“和事件在同一个节点”的连接；
 * 其他节点的用户最迟在下一次打开通知面板（或页面刷新）时看到更新。要做跨节点推送，
 * 需要控制库轮询或消息总线，属于后续工作。
 */
@Slf4j
@Service
public class NotificationStreamService {

    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();

    /** 订阅：返回的 emitter 由 Spring MVC 接管，完成/超时/出错时自动清理。 */
    public SseEmitter subscribe(String username) {
        // 0 = 不设超时；连接存活靠心跳维持（反向代理通常 60s 无数据就断）
        SseEmitter emitter = new SseEmitter(0L);
        emitters.computeIfAbsent(username, key -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> remove(username, emitter));
        emitter.onTimeout(() -> {
            remove(username, emitter);
            emitter.complete();
        });
        emitter.onError(error -> remove(username, emitter));
        try {
            emitter.send(SseEmitter.event().name("connected").data("ok"));
        } catch (Exception e) {
            // 客户端在订阅瞬间就断开：直接清理，避免留下永远发不出去的死连接
            remove(username, emitter);
        }
        log.debug("SSE 订阅 username={} connections={}", username, connectionCount(username));
        return emitter;
    }

    /** 推送未读数（通知写入后调用）。没有在线连接时静默返回。 */
    public void publishUnread(String username, long unread) {
        List<SseEmitter> list = emitters.get(username);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event()
                        .name("unread")
                        .data(Map.of("unread", unread), MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                // 连接已断开：移除，别让死连接拖累后续推送
                remove(username, emitter);
            }
        }
    }

    /** 心跳：注释行不触发前端事件，只用来保活并顺手清理写不出去的连接。 */
    @Scheduled(fixedDelayString = "${app.notification.heartbeat-ms:25000}")
    public void heartbeat() {
        emitters.forEach((username, list) -> {
            for (SseEmitter emitter : list) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (Exception e) {
                    remove(username, emitter);
                }
            }
        });
    }

    /** 当前在线连接数（测试/运维观测用）。 */
    int connectionCount(String username) {
        List<SseEmitter> list = emitters.get(username);
        return list == null ? 0 : list.size();
    }

    private void remove(String username, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emitters.get(username);
        if (list == null) {
            return;
        }
        list.remove(emitter);
        if (list.isEmpty()) {
            emitters.remove(username, list);
        }
    }
}
