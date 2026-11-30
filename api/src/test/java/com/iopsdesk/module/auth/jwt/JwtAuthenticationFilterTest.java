package com.iopsdesk.module.auth.jwt;

import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.auth.service.TokenVersionService;
import com.iopsdesk.util.CookieUtil;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 强制下线的拦截点：版本落后于控制库的 access token 不再建立认证上下文。 */
class JwtAuthenticationFilterTest {

    private final JwtTokenProvider jwt = mock(JwtTokenProvider.class);
    private final TokenVersionService versions = mock(TokenVersionService.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwt, versions);

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        ServerContextHolder.clear();
    }

    private static LoginUser user(int tokenVersion) {
        LoginUser user = new LoginUser("INV1", List.of("GRPINV"), false, "US400CND", "US400CND");
        user.setTokenVersion(tokenVersion);
        return user;
    }

    private static MockHttpServletRequest withAccessToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(CookieUtil.ACCESS, "token"));
        return request;
    }

    @Test
    void authenticatesWhenTokenVersionIsCurrent() throws Exception {
        when(jwt.parseAccess("token")).thenReturn(user(2));
        when(versions.matches("INV1", 2)).thenReturn(true);

        filter.doFilter(withAccessToken(), new MockHttpServletResponse(), new MockFilterChain());

        assertEquals("INV1", ((LoginUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                .getUsername());
        // token 里的 LPAR 仍然要生效，强制下线检查不能影响数据源路由
        assertEquals("US400CND", ServerContextHolder.get());
    }

    @Test
    void forcedLogoutRejectsAccessToken() throws Exception {
        when(jwt.parseAccess("token")).thenReturn(user(1));
        when(versions.matches("INV1", 1)).thenReturn(false);

        filter.doFilter(withAccessToken(), new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "版本已递增，旧 access token 必须变成匿名");
        assertNull(ServerContextHolder.get());
    }

    @Test
    void unparsableTokenLeavesRequestAnonymous() throws Exception {
        when(jwt.parseAccess("token")).thenThrow(new IllegalArgumentException("bad token"));

        filter.doFilter(withAccessToken(), new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
