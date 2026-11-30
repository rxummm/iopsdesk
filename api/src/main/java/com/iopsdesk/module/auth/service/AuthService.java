package com.iopsdesk.module.auth.service;

import com.iopsdesk.module.auth.dto.TokenVO;

public interface AuthService {
    TokenVO login(String username, String password, String server);

    TokenVO refresh(String refreshToken);

    /** 吊销 refreshToken（登出/轮换）；解析失败时静默忽略，保证登出幂等。 */
    void revokeRefresh(String refreshToken);

    /** 切换 LPAR 后重新签发 token：组信息与管理员标记按目标 LPAR 重新加载 */
    TokenVO reissue(String username, String server, String loginServer);

    /** 目标 LPAR 上该用户是否存在且处于启用状态（切换前的准入校验） */
    boolean existsEnabled(String server, String username);
}