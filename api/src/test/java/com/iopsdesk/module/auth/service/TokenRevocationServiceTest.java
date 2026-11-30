package com.iopsdesk.module.auth.service;

import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M-2 / 多实例回归：refreshToken 的 jti 黑名单语义（登出吊销、跨节点共享、过期自动淘汰）。 */
class TokenRevocationServiceTest {

    @Test
    void revokedJtiIsRejectedUntilItsOwnExpiry() {
        TokenRevocationService service = new TokenRevocationService(new InMemoryRevokedTokenStore());
        Date future = new Date(System.currentTimeMillis() + 60_000);

        assertFalse(service.isRevoked("jti-1"));
        service.revoke("jti-1", future);
        assertTrue(service.isRevoked("jti-1"));
        // 其他令牌不受影响，避免吊销扩散成“全员下线”
        assertFalse(service.isRevoked("jti-2"));
    }

    /** 多实例的核心保证：吊销写进共享存储，另一节点立刻能看到。 */
    @Test
    void revocationIsVisibleToOtherInstancesThroughSharedStore() {
        InMemoryRevokedTokenStore shared = new InMemoryRevokedTokenStore();
        TokenRevocationService nodeA = new TokenRevocationService(shared);
        TokenRevocationService nodeB = new TokenRevocationService(shared);

        nodeA.revoke("jti-shared", new Date(System.currentTimeMillis() + 60_000));

        assertTrue(nodeB.isRevoked("jti-shared"), "另一节点的实例必须拒绝已吊销的 refreshToken");
    }

    @Test
    void alreadyExpiredTokenNeedsNoEntry() {
        InMemoryRevokedTokenStore store = new InMemoryRevokedTokenStore();
        TokenRevocationService service = new TokenRevocationService(store);
        service.revoke("jti-old", new Date(System.currentTimeMillis() - 1_000));

        // 过期令牌本身就无法通过解析，黑名单不应留下永不过期的条目
        assertFalse(service.isRevoked("jti-old"));
        assertEquals(0, store.size());
    }

    @Test
    void cleanupDropsExpiredEntriesOnly() {
        InMemoryRevokedTokenStore store = new InMemoryRevokedTokenStore();
        TokenRevocationService service = new TokenRevocationService(store);
        // 直接写存储，模拟“过去吊销、现在已过期”的历史行（服务层不会写入过期条目）
        store.save("expired", System.currentTimeMillis() - 1_000);
        service.revoke("live", new Date(System.currentTimeMillis() + 60_000));
        assertTrue(service.isRevoked("live"));
        assertFalse(service.isRevoked("expired"));

        service.cleanupExpired();

        assertFalse(service.isRevoked("expired"));
        assertTrue(service.isRevoked("live"));
        assertEquals(1, store.size());
    }

    /** 定时任务早于迁移执行时，表不存在只应告警，不能让启动日志出现 ERROR。 */
    @Test
    void cleanupToleratesMissingTable() {
        RevokedTokenStore failing = new RevokedTokenStore() {
            @Override public void save(String jti, long expiresAtMillis) { }
            @Override public boolean exists(String jti) { return false; }
            @Override public int deleteExpired(long nowMillis) {
                throw new IllegalStateException("Table 'iopsdeskdb.revoked_token' doesn't exist");
            }
        };
        new TokenRevocationService(failing).cleanupExpired();
    }

    @Test
    void blankOrMissingJtiIsIgnored() {
        TokenRevocationService service = new TokenRevocationService(new InMemoryRevokedTokenStore());
        service.revoke(null, new Date());
        service.revoke("  ", new Date());

        assertFalse(service.isRevoked(null));
        assertFalse(service.isRevoked(""));
    }
}
