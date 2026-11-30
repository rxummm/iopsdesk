package com.iopsdesk.module.auth.service;

import com.iopsdesk.config.SqlDialect;
import com.iopsdesk.module.auth.service.impl.JdbcRevokedTokenStore;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 共享吊销表：SQL 语义（upsert / 过期过滤 / 清理）回归。 */
class JdbcRevokedTokenStoreTest {

    private final JdbcTemplate controlJdbcTemplate = mock(JdbcTemplate.class);
    private final JdbcRevokedTokenStore store =
            new JdbcRevokedTokenStore(controlJdbcTemplate, new SqlDialect(true));

    @Test
    void saveUpsertsSoRepeatedRevocationDoesNotFail() {
        long until = System.currentTimeMillis() + 60_000;

        store.save("jti-1", until);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(controlJdbcTemplate).update(sql.capture(), eq("jti-1"), any(Timestamp.class), any(Timestamp.class));
        assertTrue(sql.getValue().contains("ON DUPLICATE KEY UPDATE"), "重复吊销必须是 upsert，不能抛主键冲突");
    }

    /** AS400 上线后 upsert 用 MERGE、当前时间用 CURRENT TIMESTAMP。 */
    @Test
    void db2DialectUsesMergeAndCurrentTimestamp() {
        JdbcRevokedTokenStore db2 = new JdbcRevokedTokenStore(controlJdbcTemplate, new SqlDialect(false));

        db2.save("jti-db2", System.currentTimeMillis() + 60_000);
        ArgumentCaptor<String> saveSql = ArgumentCaptor.forClass(String.class);
        verify(controlJdbcTemplate).update(saveSql.capture(), eq("jti-db2"),
                any(Timestamp.class), any(Timestamp.class));
        assertTrue(saveSql.getValue().contains("MERGE INTO REVOKED_TOKEN"));
        assertFalse(saveSql.getValue().contains("GREATEST"));

        when(controlJdbcTemplate.queryForObject(contains("REVOKED_TOKEN"), eq(Integer.class), eq("jti-db2")))
                .thenReturn(1);
        assertTrue(db2.exists("jti-db2"));
        verify(controlJdbcTemplate).queryForObject(
                contains("EXPIRES_AT > CURRENT TIMESTAMP"), eq(Integer.class), eq("jti-db2"));
    }

    @Test
    void existsFiltersOutExpiredRows() {
        when(controlJdbcTemplate.queryForObject(contains("REVOKED_TOKEN"), eq(Integer.class), eq("jti-1")))
                .thenReturn(1);

        assertTrue(store.exists("jti-1"));
        verify(controlJdbcTemplate).queryForObject(
                contains("EXPIRES_AT > NOW(3)"), eq(Integer.class), eq("jti-1"));
    }

    @Test
    void existsTreatsMissingRowAsLiveToken() {
        when(controlJdbcTemplate.queryForObject(contains("REVOKED_TOKEN"), eq(Integer.class), eq("jti-2")))
                .thenReturn(0);

        assertFalse(store.exists("jti-2"));
    }

    @Test
    void deleteExpiredPassesCutoffTimestamp() {
        when(controlJdbcTemplate.update(contains("DELETE FROM REVOKED_TOKEN"), any(Timestamp.class))).thenReturn(3);

        assertEquals(3, store.deleteExpired(System.currentTimeMillis()));
    }
}
