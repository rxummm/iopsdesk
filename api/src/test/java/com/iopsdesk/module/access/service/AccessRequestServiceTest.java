package com.iopsdesk.module.access.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** C19：PENDING_KEY 从 MySQL 生成列改成应用维护后，表达式必须保持原语义。 */
class AccessRequestServiceTest {

    @Test
    void pendingKeyMatchesLegacyGeneratedColumn() {
        assertEquals("SALES1|ORDER", AccessRequestService.pendingKey("SALES1", "ORDER"));
    }
}
