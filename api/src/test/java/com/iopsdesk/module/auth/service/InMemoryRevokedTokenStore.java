package com.iopsdesk.module.auth.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 单测用内存实现：模拟“多个节点共享同一份吊销名单”。 */
public class InMemoryRevokedTokenStore implements RevokedTokenStore {

    private final Map<String, Long> entries = new ConcurrentHashMap<>();

    @Override
    public void save(String jti, long expiresAtMillis) {
        entries.merge(jti, expiresAtMillis, Math::max);
    }

    @Override
    public boolean exists(String jti) {
        Long until = entries.get(jti);
        return until != null && until > System.currentTimeMillis();
    }

    @Override
    public int deleteExpired(long nowMillis) {
        int before = entries.size();
        entries.entrySet().removeIf(entry -> entry.getValue() <= nowMillis);
        return before - entries.size();
    }

    int size() {
        return entries.size();
    }
}
