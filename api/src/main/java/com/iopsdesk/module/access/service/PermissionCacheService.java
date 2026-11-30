package com.iopsdesk.module.access.service;

import com.iopsdesk.common.constants.CacheNames;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 权限相关缓存的唯一清理入口。
 * <p>
 * 原先菜单变更、授权变更、审批通过三处各写一遍 {@code cache.clear()} + {@code evictAll()}，
 * 漏清任何一套都会让权限变更“看起来没生效”。这里把三套缓存（menus / userGroups / effectiveAccess）
 * 收口到一处，调用方只声明“影响范围”。
 */
@Service
@RequiredArgsConstructor
public class PermissionCacheService {

    private final CacheManager cacheManager;
    private final AccessEvaluator accessEvaluator;

    /** 菜单或用户组成员变化：菜单树、组缓存、有效权限三套全部失效。 */
    public void invalidateAll() {
        clear(CacheNames.MENUS);
        clear(CacheNames.USER_GROUPS);
        accessEvaluator.evictAll();
    }

    /** 仅菜单结构变化：组关系没变，清菜单树与有效权限。 */
    public void invalidateMenus() {
        clear(CacheNames.MENUS);
        accessEvaluator.evictAll();
    }

    /** 仅授权行变化：菜单树与组关系没变，只需重算有效权限。 */
    public void invalidateAccess() {
        accessEvaluator.evictAll();
    }

    /** 事务提交后再清缓存，避免并发请求在提交前把旧值重新写回缓存。 */
    public void invalidateMenusAfterCommit() {
        afterCommit(this::invalidateMenus);
    }

    public void invalidateAccessAfterCommit() {
        afterCommit(this::invalidateAccess);
    }

    private void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private void clear(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
        }
    }
}