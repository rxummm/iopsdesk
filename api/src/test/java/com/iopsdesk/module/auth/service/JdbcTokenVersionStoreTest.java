package com.iopsdesk.module.auth.service;

import com.iopsdesk.config.SqlDialect;
import com.iopsdesk.module.auth.service.impl.JdbcTokenVersionStore;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcTokenVersionStoreTest {

    private final JdbcTemplate controlJdbcTemplate = mock(JdbcTemplate.class);
    private final JdbcTokenVersionStore store =
            new JdbcTokenVersionStore(controlJdbcTemplate, new SqlDialect(true));

    @Test
    void missingRowCountsAsZero() {
        when(controlJdbcTemplate.queryForList(contains("USER_TOKEN_VERSION"), eq(Integer.class), eq("INV1")))
                .thenReturn(Collections.emptyList());

        assertEquals(0, store.current("INV1"));
    }

    @Test
    void nullVersionCountsAsZero() {
        when(controlJdbcTemplate.queryForList(contains("USER_TOKEN_VERSION"), eq(Integer.class), eq("INV1")))
                .thenReturn(Collections.singletonList(null));

        assertEquals(0, store.current("INV1"));
    }

    /** AS400 上线后必须走 Db2 MERGE，不能把 MySQL 的 ON DUPLICATE 打到 Db2。 */
    @Test
    void bumpUsesDb2MergeWhenNotFakeMode() {
        when(controlJdbcTemplate.queryForList(contains("USER_TOKEN_VERSION"), eq(Integer.class), eq("INV1")))
                .thenReturn(List.of(7));

        JdbcTokenVersionStore db2 = new JdbcTokenVersionStore(controlJdbcTemplate, new SqlDialect(false));
        assertEquals(7, db2.bump("INV1"));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(controlJdbcTemplate).update(sql.capture(), eq("INV1"));
        assertTrue(sql.getValue().contains("MERGE INTO USER_TOKEN_VERSION"));
        assertFalse(sql.getValue().contains("ON DUPLICATE KEY"));
    }

    @Test
    void bumpUpsertsThenReadsBackNewVersion() {
        when(controlJdbcTemplate.queryForList(contains("USER_TOKEN_VERSION"), eq(Integer.class), eq("INV1")))
                .thenReturn(List.of(4));

        assertEquals(4, store.bump("INV1"));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(controlJdbcTemplate).update(sql.capture(), eq("INV1"));
        // 并发强制下线必须靠单条 upsert 自增，不能先查后写
        assertEquals(true, sql.getValue().contains("ON DUPLICATE KEY UPDATE"));
    }
}
