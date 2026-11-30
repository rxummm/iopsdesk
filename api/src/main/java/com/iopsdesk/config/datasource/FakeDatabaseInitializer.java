package com.iopsdesk.config.datasource;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 模拟环境建库唯一入口。
 *
 * 原先 {@code DataSourceConfig} 与 {@code DatabaseMigrationRunner} 各写一遍
 * {@code CREATE DATABASE IF NOT EXISTS} 循环，容易改一处漏一处；
 * 现在统一收敛到这里，并且只在 {@code fake-mode} 下执行。
 *
 * 调用时机必须在连接池创建之前：Hikari 在 Bean 初始化阶段就会建连，
 * 库不存在会直接启动失败。
 */
public final class FakeDatabaseInitializer {

    private FakeDatabaseInitializer() {
    }

    public static void ensureDatabases(JdbcTemplate controlJdbcTemplate, As400Servers servers) {
        if (!servers.isFakeMode()) {
            return;
        }
        String controlDatabase = servers.databaseOf(servers.getDefaultServer());
        for (String server : servers.getServers()) {
            String database = servers.databaseOf(server);
            if (database.equals(controlDatabase)) {
                continue;
            }
            controlJdbcTemplate.execute("CREATE DATABASE IF NOT EXISTS `" + database
                    + "` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
        }
    }
}