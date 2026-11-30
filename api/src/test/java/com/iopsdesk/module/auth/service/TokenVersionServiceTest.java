package com.iopsdesk.module.auth.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 强制下线语义：版本递增后旧令牌（含无 ver 声明的旧 token）必须被拒绝。 */
class TokenVersionServiceTest {

    private final InMemoryTokenVersionStore store = new InMemoryTokenVersionStore();
    private final TokenVersionService service = new TokenVersionService(store, 10);

    @Test
    void userWithoutVersionRecordCountsAsZero() {
        assertEquals(0, service.current("INV1"));
        // 升级前签发的 token 没有 ver 声明，解析为 0 —— 升级本身不会把所有人踢下线
        assertTrue(service.matches("INV1", 0));
    }

    @Test
    void bumpInvalidatesTokensIssuedBeforeIt() {
        assertTrue(service.matches("INV1", 0));

        int version = service.bump("INV1");

        assertEquals(1, version);
        assertFalse(service.matches("INV1", 0), "旧 token 必须失效");
        assertTrue(service.matches("INV1", 1), "重新登录拿到的新版本仍有效");
    }

    @Test
    void bumpIsVisibleImmediatelyOnTheSameNode() {
        // 先读一次把 0 放进缓存，再递增：本节点必须立刻看到新版本，不能等缓存过期
        service.current("INV1");
        service.bump("INV1");

        assertFalse(service.matches("INV1", 0));
    }

    @Test
    void usernameIsNormalizedToUpperCase() {
        service.bump("inv1");

        assertEquals(1, service.current("INV1"));
        assertEquals(1, service.current(" inv1 "));
    }

    @Test
    void blankUsernameIsTreatedAsNoVersion() {
        assertEquals(0, service.current(null));
        assertEquals(0, service.current("  "));
    }
}
