package com.iopsdesk.module.auth.service.impl;

import com.iopsdesk.config.SqlDialect;
import com.iopsdesk.module.auth.service.RevokedTokenStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;

/**
 * 控制库版的吊销名单：4 台 LPAR 的业务库不放数据，所有节点读写同一张表。
 * <p>
 * 只有 refresh 时才查一次（不是每个请求都查），单次主键查询的成本可以忽略，
 * 因此不做本地缓存——任何本地缓存都会把“登出立即生效”变成“最多延迟 N 秒生效”。
 * <p>
 * MySQL / Db2 方言由 {@link SqlDialect} 自动选择，上线无需改 Java 源码。
 */
@Component
public class JdbcRevokedTokenStore implements RevokedTokenStore {

    private final JdbcTemplate controlJdbcTemplate;
    private final SqlDialect dialect;

    public JdbcRevokedTokenStore(@Qualifier("controlJdbcTemplate") JdbcTemplate controlJdbcTemplate,
                                 SqlDialect dialect) {
        this.controlJdbcTemplate = controlJdbcTemplate;
        this.dialect = dialect;
    }

    @Override
    public void save(String jti, long expiresAtMillis) {
        // 同一 jti 可能被并发轮换/登出重复吊销：用 upsert 而不是裸 INSERT，避免主键冲突变成 500。
        // Db2 不支持 GREATEST，改用 CASE；MERGE 与 MySQL 版本一样只传 3 个参数。
        String sql = dialect.isMysql()
                ? "INSERT INTO REVOKED_TOKEN (JTI, EXPIRES_AT) VALUES (?, ?) "
                        + "ON DUPLICATE KEY UPDATE EXPIRES_AT = GREATEST(EXPIRES_AT, ?)"
                : "MERGE INTO REVOKED_TOKEN AS T "
                        + "USING (VALUES (CAST(? AS VARCHAR(64)), CAST(? AS TIMESTAMP), CAST(? AS TIMESTAMP))) "
                        + "AS V (JTI, NEW_EXPIRES, DUP_EXPIRES) "
                        + "ON T.JTI = V.JTI "
                        + "WHEN MATCHED THEN UPDATE SET EXPIRES_AT = "
                        + "CASE WHEN T.EXPIRES_AT > V.DUP_EXPIRES THEN T.EXPIRES_AT ELSE V.DUP_EXPIRES END "
                        + "WHEN NOT MATCHED THEN INSERT (JTI, EXPIRES_AT) VALUES (V.JTI, V.NEW_EXPIRES)";
        controlJdbcTemplate.update(sql, jti, timestamp(expiresAtMillis), timestamp(expiresAtMillis));
    }

    @Override
    public boolean exists(String jti) {
        // 顺手按过期时间过滤：清理任务没跑到之前，过期令牌也不该被判定为“已吊销”。
        // MySQL 用 NOW(3)，Db2 for i 用 CURRENT TIMESTAMP。
        String sql = "SELECT COUNT(*) FROM REVOKED_TOKEN WHERE JTI = ? AND EXPIRES_AT > "
                + (dialect.isMysql() ? "NOW(3)" : "CURRENT TIMESTAMP");
        Integer count = controlJdbcTemplate.queryForObject(sql, Integer.class, jti);
        return count != null && count > 0;
    }

    @Override
    public int deleteExpired(long nowMillis) {
        return controlJdbcTemplate.update(
                "DELETE FROM REVOKED_TOKEN WHERE EXPIRES_AT <= ?", timestamp(nowMillis));
    }

    private Timestamp timestamp(long millis) {
        return new Timestamp(millis);
    }
}
