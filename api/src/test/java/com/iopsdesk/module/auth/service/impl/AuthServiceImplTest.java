package com.iopsdesk.module.auth.service.impl;

import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.config.datasource.As400Servers;
import com.iopsdesk.module.access.service.AccessEvaluator;
import com.iopsdesk.module.auth.dto.TokenVO;
import com.iopsdesk.module.auth.jwt.JwtTokenProvider;
import com.iopsdesk.module.auth.mapper.LoginAttemptMapper;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.auth.service.InMemoryTokenVersionStore;
import com.iopsdesk.module.auth.service.TokenRevocationService;
import com.iopsdesk.module.auth.service.TokenVersionService;
import com.iopsdesk.module.menu.service.GroupQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * M-2 回归：refreshToken 轮换与登出吊销。
 * <p>
 * 只有“解析成功 → 检查黑名单 → 复检账号 → 吊销旧 jti → 重签”这条链路完整才有效，
 * 任何一步被删掉都会让旧 refreshToken 继续可用，所以这里逐条断言。
 */
class AuthServiceImplTest {

    private JwtTokenProvider jwt;
    private TokenRevocationService revocation;
    private TokenVersionService versions;
    private AuthServiceImpl service;

    private static LoginUser user() {
        return new LoginUser("INV1", List.of("GRPINV"), false, "US400CND", "US400CND");
    }

    private static JwtTokenProvider.ParsedToken parsed(String jti, long expiresInMillis) {
        return new JwtTokenProvider.ParsedToken(user(), jti,
                new Date(System.currentTimeMillis() + expiresInMillis));
    }

    @BeforeEach
    void setUp() {
        jwt = mock(JwtTokenProvider.class);
        revocation = new TokenRevocationService(new com.iopsdesk.module.auth.service.InMemoryRevokedTokenStore());
        versions = new TokenVersionService(new InMemoryTokenVersionStore(), 10);
        As400Servers servers = mock(As400Servers.class);
        when(servers.contains(anyString())).thenReturn(true);
        when(servers.normalize(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        when(servers.getDefaultServer()).thenReturn("US400CND");

        service = spy(new AuthServiceImpl(mock(LoginAttemptMapper.class),
                mock(GroupQueryService.class), mock(AccessEvaluator.class), jwt, revocation, versions,
                mock(JdbcTemplate.class), servers));
        ReflectionTestUtils.setField(service, "fakeMode", true);
        doReturn(true).when(service).existsEnabled(anyString(), anyString());
    }

    @Test
    void revokedRefreshTokenIsRejected() {
        when(jwt.parseRefreshToken("old")).thenReturn(parsed("jti-1", 60_000));
        revocation.revoke("jti-1", new Date(System.currentTimeMillis() + 60_000));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.refresh("old"));

        assertEquals(ErrorCode.UNAUTHORIZED.getCode(), ex.getCode());
        verify(jwt, never()).issue(any());
    }

    @Test
    void refreshRotatesAndRevokesThePreviousJti() {
        when(jwt.parseRefreshToken("old")).thenReturn(parsed("jti-1", 60_000));
        when(jwt.issue(any())).thenReturn(new TokenVO("access-2", "refresh-2", 1800L));

        TokenVO token = service.refresh("old");

        assertEquals("refresh-2", token.getRefreshToken());
        assertTrue(revocation.isRevoked("jti-1"), "旧 refreshToken 必须立即失效");
        verify(jwt).issue(argThat(u -> "INV1".equals(u.getUsername())
                && "US400CND".equals(u.getServer())));
    }

    @Test
    void forcedLogoutInvalidatesRefreshTokenWithoutJtiRevocation() {
        when(jwt.parseRefreshToken("old")).thenReturn(parsed("jti-1", 60_000));
        // 管理员强制下线：版本 +1，令牌里的 ver 仍是 0
        versions.bump("INV1");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.refresh("old"));

        assertEquals(ErrorCode.UNAUTHORIZED.getCode(), ex.getCode());
        verify(jwt, never()).issue(any());
    }

    @Test
    void disabledAccountCannotExtendSession() {
        when(jwt.parseRefreshToken("old")).thenReturn(parsed("jti-1", 60_000));
        doReturn(false).when(service).existsEnabled(anyString(), anyString());

        BusinessException ex = assertThrows(BusinessException.class, () -> service.refresh("old"));

        assertEquals(ErrorCode.UNAUTHORIZED.getCode(), ex.getCode());
        // 账号已禁用时不必再吊销，令牌过期后自然失效
        assertFalse(revocation.isRevoked("jti-1"));
        verify(jwt, never()).issue(any());
    }

    @Test
    void logoutRevokesRefreshTokenAndToleratesGarbage() {
        when(jwt.parseRefreshToken("good")).thenReturn(parsed("jti-1", 60_000));
        when(jwt.parseRefreshToken("broken")).thenThrow(new IllegalArgumentException("bad token"));

        service.revokeRefresh("good");
        assertTrue(revocation.isRevoked("jti-1"));

        // 登出必须幂等：令牌被篡改/已过期时仍返回成功，不能把用户卡在登录态
        service.revokeRefresh("broken");
        service.revokeRefresh(null);
        service.revokeRefresh("  ");
    }
}
