package com.iopsdesk.module.menu.service;

import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.common.constants.CacheNames;
import com.iopsdesk.config.datasource.ServerContextHolder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 用户组查询走「当前 LPAR」的业务数据源（4 台 LPAR 用户目录各自独立），并用 Caffeine 缓存。
 * fake-mode=true 时查 MySQL 的 FAKE_USER_GROUP；真实环境查 QSYS2.GROUP_PROFILE_ENTRIES。
 * 缓存键必须带 server 前缀，否则切换 LPAR 后会读到上一台机器的组。
 */
@Service
public class GroupQueryService {

    private final JdbcTemplate jdbcTemplate;
    private final CacheManager cacheManager;

    @Value("${app.fake-mode:true}")
    private boolean fakeMode;

    public GroupQueryService(@Qualifier("businessJdbcTemplate") JdbcTemplate jdbcTemplate,
                             CacheManager cacheManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.cacheManager = cacheManager;
    }

    @SuppressWarnings("unchecked")
    public List<String> queryGroups(String username) {
        if (username == null || username.isBlank()) {
            return List.of();
        }
        String key = TextNormalizer.upperOrEmpty(username);
        Cache cache = cacheManager.getCache(CacheNames.USER_GROUPS);
        Cache.ValueWrapper cached = cache.get(ServerContextHolder.cacheKey(key));
        if (cached != null && cached.get() instanceof List<?> list) {
            return (List<String>) list;
        }

        String sql = fakeMode
                ? "SELECT GROUP_PROFILE_NAME FROM FAKE_USER_GROUP WHERE UPPER(USER_PROFILE_NAME) = ?"
                : "SELECT GROUP_PROFILE_NAME FROM QSYS2.GROUP_PROFILE_ENTRIES WHERE UPPER(USER_PROFILE_NAME) = ?";

        List<String> groups = jdbcTemplate.queryForList(sql, String.class, key)
                .stream()
                .filter(g -> g != null && !g.isBlank())
                .map(TextNormalizer::upper)
                .distinct()
                .toList();

        cache.put(ServerContextHolder.cacheKey(key), groups);
        return groups;
    }

    /** 全部已知组名，用于启动巡检（真实 AS400 环境查不到时返回空列表）。 */
    public List<String> allGroups() {
        try {
            String sql = fakeMode
                    ? "SELECT DISTINCT GROUP_PROFILE_NAME FROM FAKE_USER_GROUP"
                    : "SELECT DISTINCT GROUP_PROFILE_NAME FROM QSYS2.GROUP_PROFILE_ENTRIES";
            return jdbcTemplate.queryForList(sql, String.class).stream()
                    .filter(g -> g != null && !g.isBlank())
                    .map(TextNormalizer::upper)
                    .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    public void clearCache() {
        Cache cache = cacheManager.getCache(CacheNames.USER_GROUPS);
        if (cache != null) {
            cache.clear();
        }
    }
}