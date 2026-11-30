package com.iopsdesk.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.iopsdesk.common.constants.CacheNames;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/**
 * Caffeine 缓存菜单、用户组、权限求值结果。变更时由管理接口主动 clear，不能只靠 TTL。
 * <p>
 * 菜单/权限/用户组已按 LPAR 下沉，缓存键统一带 server 前缀（见 ServerContextHolder#cacheKey），
 * 所以同一个 cache 里会同时存在 4 台 LPAR 的条目，容量按“4 台 × 用户数”预留。
 * 切换 LPAR 不需要清缓存：键不同，天然命中各自那一份。
 */
@Configuration
public class CacheConfig {

    @Bean
    public CacheManager cacheManager() {
        // superAdmins 缓存随 SuperAdminChecker/SuperAdminMapper 一起下线，不再注册
        CaffeineCacheManager manager = new CaffeineCacheManager(
                CacheNames.MENUS, CacheNames.USER_GROUPS, CacheNames.EFFECTIVE_ACCESS);
        manager.setCaffeine(Caffeine.newBuilder()
                // 4 台 LPAR × (菜单 1 + 组若干 + 用户求值若干)，1000 在演示环境够用；
                // 命中率下降时先看是不是被 LPAR 维度稀释了，再调大。
                .maximumSize(4000)
                .expireAfterWrite(5, TimeUnit.MINUTES)
                .recordStats());
        return manager;
    }
}