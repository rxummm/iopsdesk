package com.iopsdesk.module.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.iopsdesk.common.TextNormalizer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 用户令牌版本：access 每次请求都要比对，所以本地缓存几秒。
 * <p>
 * 缓存带来的唯一代价是“强制下线在各节点的生效延迟 ≤ cache-seconds（默认 10 秒）”，
 * 换掉的是一次请求一次控制库查询。缓存只存版本号，不含任何身份信息。
 */
@Slf4j
@Service
public class TokenVersionService {

    private final TokenVersionStore store;
    private final Cache<String, Integer> cache;

    public TokenVersionService(TokenVersionStore store,
                               @Value("${app.auth.token-version.cache-seconds:10}") long cacheSeconds) {
        this.store = store;
        this.cache = Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, cacheSeconds)))
                .build();
        log.info("令牌版本缓存有效期 {}s（强制下线的跨节点生效延迟上限）", Math.max(1, cacheSeconds));
    }

    /** 当前版本；无记录为 0。 */
    public int current(String username) {
        String user = TextNormalizer.upperOrEmpty(username);
        if (user.isEmpty()) {
            return 0;
        }
        Integer version = cache.get(user, store::current);
        return version == null ? 0 : version;
    }

    /** 令牌里的版本是否仍有效。旧 token 没有 ver 声明 → 0，与“无版本记录”一致。 */
    public boolean matches(String username, int tokenVersion) {
        return current(username) == tokenVersion;
    }

    /** 强制下线：版本 +1，并立即刷新本节点缓存（其他节点最迟 cache-seconds 后生效）。 */
    public int bump(String username) {
        String user = TextNormalizer.upperOrEmpty(username);
        int version = store.bump(user);
        cache.put(user, version);
        log.info("已强制下线 username={}，令牌版本 -> {}", user, version);
        return version;
    }
}
