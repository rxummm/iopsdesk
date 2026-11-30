package com.iopsdesk.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 错误码文案热加载：枚举提供默认值，ERROR_CODE 表提供运行时文案。
 * 只在迁移完成后加载一次（{@link ApplicationRunner}），此前表可能还不存在，
 * 提前加载只会白白产生一条"首次加载失败"告警（P1-4）。
 */
@Slf4j
@Component
public class ErrorCodeRegistry implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;
    private final ConcurrentHashMap<Integer, String> messages = new ConcurrentHashMap<>();

    public ErrorCodeRegistry(@Qualifier("controlJdbcTemplate") JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 迁移完成后立即加载一次（迁移 Runner 的 order 更靠前，此处必然在表已就绪之后执行） */
    @Override
    @Order(Ordered.HIGHEST_PRECEDENCE + 300)
    public void run(ApplicationArguments args) {
        try {
            reload();
        } catch (Exception e) {
            log.warn("错误码文案迁移后加载失败，将在定时任务中重试：{}", e.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${app.error-code.refresh-ms:60000}")
    public void scheduledReload() {
        try {
            reload();
        } catch (Exception e) {
            log.warn("错误码文案定时刷新失败：{}", e.getMessage());
        }
    }

    public void reload() {
        ConcurrentHashMap<Integer, String> fresh = new ConcurrentHashMap<>();
        jdbcTemplate.query("SELECT CODE, MESSAGE FROM ERROR_CODE WHERE ENABLED = 1", rs -> {
            fresh.put(rs.getInt("CODE"), rs.getString("MESSAGE"));
        });
        messages.clear();
        messages.putAll(fresh);
        log.info("错误码文案已刷新，共 {} 条", fresh.size());
    }

    public String message(ErrorCode errorCode) {
        String hot = messages.get(errorCode.getCode());
        return hot == null || hot.isBlank() ? errorCode.getDefaultMessage() : hot;
    }

    public String message(int code) {
        return message(ErrorCode.of(code));
    }
}