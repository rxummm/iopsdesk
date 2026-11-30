package com.iopsdesk.module.auth.service.impl;

import com.iopsdesk.config.SqlDialect;
import com.iopsdesk.module.auth.service.TokenVersionStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class JdbcTokenVersionStore implements TokenVersionStore {

    private final JdbcTemplate controlJdbcTemplate;
    private final SqlDialect dialect;

    public JdbcTokenVersionStore(@Qualifier("controlJdbcTemplate") JdbcTemplate controlJdbcTemplate,
                                 SqlDialect dialect) {
        this.controlJdbcTemplate = controlJdbcTemplate;
        this.dialect = dialect;
    }

    @Override
    public int current(String username) {
        List<Integer> rows = controlJdbcTemplate.queryForList(
                "SELECT VERSION FROM USER_TOKEN_VERSION WHERE USERNAME = ?", Integer.class, username);
        return rows.isEmpty() || rows.get(0) == null ? 0 : rows.get(0);
    }

    @Override
    public int bump(String username) {
        // 一条语句完成“没有就建、有就 +1”，避免并发强制下线时互相覆盖。
        // MySQL 用 ON DUPLICATE KEY；Db2 for i 用 MERGE（两者都只传一个参数）。
        String sql = dialect.isMysql()
                ? "INSERT INTO USER_TOKEN_VERSION (USERNAME, VERSION) VALUES (?, 1) "
                        + "ON DUPLICATE KEY UPDATE VERSION = VERSION + 1"
                : "MERGE INTO USER_TOKEN_VERSION AS T "
                        + "USING (VALUES (CAST(? AS VARCHAR(128)), 1)) AS V (USERNAME, VERSION) "
                        + "ON T.USERNAME = V.USERNAME "
                        + "WHEN MATCHED THEN UPDATE SET VERSION = T.VERSION + 1 "
                        + "WHEN NOT MATCHED THEN INSERT (USERNAME, VERSION) VALUES (V.USERNAME, V.VERSION)";
        controlJdbcTemplate.update(sql, username);
        return current(username);
    }
}
