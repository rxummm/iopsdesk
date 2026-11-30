package com.iopsdesk.module.auth.service;

/**
 * refreshToken 吊销名单的存储端口。
 * <p>
 * 生产实现是控制库表（{@code JdbcRevokedTokenStore}）：多实例共享一份名单，
 * 任一节点登出或轮换后，其余节点在下一次刷新时即可拒绝旧 jti。
 * 单测用内存实现替换，保持 {@link TokenRevocationService} 的行为可测。
 */
public interface RevokedTokenStore {

    /** 记录一个已吊销的 jti，保留到该令牌自身的过期时间。 */
    void save(String jti, long expiresAtMillis);

    /** 该 jti 是否仍在吊销名单内且尚未过期。 */
    boolean exists(String jti);

    /** 删除已过期条目，返回删除行数。 */
    int deleteExpired(long nowMillis);
}
