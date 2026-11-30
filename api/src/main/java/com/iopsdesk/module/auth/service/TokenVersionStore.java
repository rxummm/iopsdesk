package com.iopsdesk.module.auth.service;

/**
 * 用户令牌版本的存储端口（控制库）。
 * <p>
 * 语义：用户不存在版本记录时返回 0；令牌里没有 ver 声明（本次升级前签发的旧 token）也按 0 处理，
 * 所以升级本身不会让所有人的会话立刻失效。
 */
public interface TokenVersionStore {

    /** 当前版本；无记录返回 0。 */
    int current(String username);

    /** 版本 +1（不存在则置 1），返回递增后的版本。 */
    int bump(String username);
}
