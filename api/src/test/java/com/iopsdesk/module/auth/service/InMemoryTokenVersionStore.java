package com.iopsdesk.module.auth.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 单测用内存实现；语义与控制库表一致（无记录 = 0）。 */
public class InMemoryTokenVersionStore implements TokenVersionStore {

    private final Map<String, Integer> versions = new ConcurrentHashMap<>();

    @Override
    public int current(String username) {
        return versions.getOrDefault(username, 0);
    }

    @Override
    public int bump(String username) {
        return versions.merge(username, 1, Integer::sum);
    }
}
