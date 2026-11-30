package com.iopsdesk.module.auth.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Date;

/**
 * refreshToken 的 jti 黑名单。
 * <p>
 * 名单存在控制库（见 {@link RevokedTokenStore}）：多实例部署时登出/轮换立即在所有节点生效，
 * 不再是“本进程有效、另一台机器仍放行”。只有 refresh 路径会查询，没必要做本地缓存。
 * 条目按令牌自身过期时间清理，避免无界增长。
 */
@Slf4j
@Service
public class TokenRevocationService {

    /** DATETIME 上限远小于 Long.MAX_VALUE：没有 exp 的异常令牌按 30 天封顶，避免写库溢出。 */
    private static final long MAX_RETENTION_MS = 30L * 24 * 60 * 60 * 1000;

    private final RevokedTokenStore store;

    public TokenRevocationService(RevokedTokenStore store) {
        this.store = store;
    }

    public void revoke(String jti, Date expiration) {
        if (jti == null || jti.isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        long until = expiration == null ? now + MAX_RETENTION_MS : expiration.getTime();
        if (until <= now) {
            // 已过期的令牌本身无法通过解析，黑名单不必留条目（否则等于永不过期行）
            return;
        }
        store.save(jti, Math.min(until, now + MAX_RETENTION_MS));
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        return store.exists(jti);
    }

    @Scheduled(fixedDelay = 600_000)
    public void cleanupExpired() {
        // 定时任务的首次执行早于 ApplicationRunner 迁移；全新库上 REVOKED_TOKEN 还不存在。
        // 这里降级为 WARN，避免启动日志出现误导性的 ERROR（下一次执行时表已建好）。
        try {
            int removed = store.deleteExpired(System.currentTimeMillis());
            if (removed > 0) {
                log.info("清理过期吊销记录 {} 条", removed);
            }
        } catch (Exception e) {
            log.warn("清理过期吊销记录失败（控制库表可能尚未建好）: {}", e.getMessage());
        }
    }
}
