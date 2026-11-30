package com.iopsdesk.config.datasource;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 4 台 AS400 服务器的逻辑配置。当前阶段 fake-mode=true，用 MySQL 库模拟；
 * 后续切真实 AS400 时只需要改 fake-mode / url-template / 密码，不需要改业务代码。
 */
@Getter
@Component
public class As400Servers {

    @Value("${app.as400.default-server:US400CND}")
    private String defaultServer;

    @Value("${app.as400.servers:US400CNA,US400CND,US400HK,US400HKD}")
    private String serversConfig;

    @Value("${app.as400.server-databases:}")
    private String databasesConfig;

    /** server=主机名 映射；真实环境每台 LPAR 主机名不同，登录时按所选 server 校验密码 */
    @Value("${app.as400.server-hosts:}")
    private String hostsConfig;

    /** 未在 server-hosts 中显式配置时的兜底主机（兼容旧的单机配置） */
    @Value("${app.as400.host:localhost}")
    private String defaultHost;

    @Value("${app.fake-mode:true}")
    private boolean fakeMode;

    private List<String> servers;
    private Map<String, String> databases;
    private Map<String, String> hosts;

    @PostConstruct
    public void init() {
        servers = Arrays.stream(serversConfig.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(Locale.ROOT)).toList();
        databases = new LinkedHashMap<>();
        for (String pair : databasesConfig.split(",")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                databases.put(pair.substring(0, idx).trim().toUpperCase(Locale.ROOT),
                        pair.substring(idx + 1).trim());
            }
        }
        hosts = new LinkedHashMap<>();
        for (String pair : hostsConfig.split(",")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                hosts.put(pair.substring(0, idx).trim().toUpperCase(Locale.ROOT),
                        pair.substring(idx + 1).trim());
            }
        }
        defaultServer = defaultServer.trim().toUpperCase(Locale.ROOT);
        if (!servers.contains(defaultServer)) {
            throw new IllegalStateException("默认 AS400 服务器 " + defaultServer + " 不在 servers 列表中");
        }
        // N-01：真实模式下业务库 JDBC 用 hostOf(server) 填 URL，主机映射缺失会连到错误地址。
        // 这里在启动期就把问题暴露出来，而不是等 Hikari 建连失败再排查。
        if (!fakeMode) {
            List<String> missing = servers.stream()
                    .filter(server -> hosts.get(server) == null || hosts.get(server).isBlank())
                    .toList();
            if (!missing.isEmpty()) {
                throw new IllegalStateException("真实 AS400 模式必须为每个 LPAR 配置 app.as400.server-hosts，"
                        + "缺失: " + missing + "（例：US400CND=10.1.1.11,US400CNA=10.1.1.10）");
            }
        }
    }

    public boolean contains(String server) {
        return server != null && servers.contains(server.trim().toUpperCase(Locale.ROOT));
    }

    public String normalize(String server) {
        return server == null ? defaultServer : server.trim().toUpperCase(Locale.ROOT);
    }

    public String databaseOf(String server) {
        String db = databases.get(normalize(server));
        if (db == null || db.isBlank()) {
            throw new IllegalStateException("未配置 AS400 服务器对应的数据库: " + server);
        }
        return db;
    }

    /**
     * 该 server 的 AS400 主机名。未显式配置时回落到 app.as400.host，
     * 保证从单机配置升级上来时行为不变。
     */
    public String hostOf(String server) {
        String host = hosts.get(normalize(server));
        return host == null || host.isBlank() ? defaultHost : host;
    }
}