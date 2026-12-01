package com.iopsdesk.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * 启动期安全护栏：
 * - 生产（ibmi profile）禁止 fake-mode（否则会用 FAKE_USER 明文密码认证）；
 * - 生产禁止 MySQL 使用默认 root 密码或缺失地址/账号；
 * - 非生产使用 fake-mode 时打一条显式告警，避免误以为连的是真实 AS400。
 *
 * <p>N-02：此前只检查名为 {@code prod} 的 profile，而生产实际使用 {@code ibmi}，
 * 导致"禁止 root 密码"分支永远不会执行。现在两个名字都覆盖，并把控制库账号校验一并纳入。
 */
@Slf4j
@Component
public class StartupSecurityGuard {

    private final Environment environment;

    @Value("${app.fake-mode:true}")
    private boolean fakeMode;

    @Value("${app.mysql.url:}")
    private String mysqlUrl;

    @Value("${app.mysql.username:}")
    private String mysqlUsername;

    @Value("${app.mysql.password:}")
    private String mysqlPassword;

    /** 控制库方言：db2 时控制库在 AS400，MySQL 变量完全不需要（P9） */
    @Value("${app.control.db-type:mysql}")
    private String controlDbType;

    public StartupSecurityGuard(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void verify() {
        boolean prod = Arrays.asList(environment.getActiveProfiles()).stream()
                .anyMatch(profile -> "ibmi".equals(profile) || "prod".equals(profile));
        if (prod && fakeMode) {
            throw new IllegalStateException("生产环境禁止 app.fake-mode=true，请连接真实 AS400 或显式关闭");
        }
        boolean controlIsDb2 = "db2".equalsIgnoreCase(controlDbType);
        if (prod && !controlIsDb2) {
            StringBuilder problems = new StringBuilder();
            if (mysqlUrl == null || mysqlUrl.isBlank()) {
                problems.append("MYSQL_URL 未配置；");
            }
            if (mysqlUsername == null || mysqlUsername.isBlank()) {
                problems.append("MYSQL_USERNAME 未配置；");
            }
            if (mysqlPassword == null || mysqlPassword.isBlank()) {
                problems.append("MYSQL_PASSWORD 未配置；");
            } else if ("root".equals(mysqlPassword)) {
                problems.append("MYSQL_PASSWORD 仍为默认 root；");
            }
            if (!problems.isEmpty()) {
                throw new IllegalStateException("生产控制库配置不合规：" + problems
                        + "请使用专用账号并按 ADDENVVAR LEVEL(*SYS) 注入");
            }
        }
        if (prod && controlIsDb2) {
            log.info("控制库方言=db2（AS400），跳过 MYSQL_* 校验");
        }
        if (fakeMode) {
            log.warn("当前处于 fake-mode：认证使用 FAKE_USER 明文密码，仅限本地/演示环境");
        }
    }
}
