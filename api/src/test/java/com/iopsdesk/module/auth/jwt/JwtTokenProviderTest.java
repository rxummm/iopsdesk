package com.iopsdesk.module.auth.jwt;

import com.iopsdesk.module.auth.dto.TokenVO;
import com.iopsdesk.module.auth.security.LoginUser;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtTokenProviderTest {

    private JwtTokenProvider provider(String activeKid) {
        JwtTokenProvider provider = new JwtTokenProvider();
        String k1 = "b64:" + Base64.getEncoder().encodeToString(
                "first-signing-secret-32-bytes-minimum".getBytes(StandardCharsets.UTF_8));
        String k2 = "b64:" + Base64.getEncoder().encodeToString(
                "second-signing-secret-32-bytes-minimum".getBytes(StandardCharsets.UTF_8));
        ReflectionTestUtils.setField(provider, "keysConfig", "k1=" + k1 + ",k2=" + k2);
        ReflectionTestUtils.setField(provider, "activeKidConfig", activeKid);
        ReflectionTestUtils.setField(provider, "accessMinutes", 30L);
        ReflectionTestUtils.setField(provider, "refreshDays", 7L);
        provider.init();
        return provider;
    }

    @Test
    void issuesAccessAndRefreshWithRotation() {
        JwtTokenProvider provider = provider("k1");
        LoginUser user = new LoginUser("ITADMIN", List.of("GRPIT"), true);

        TokenVO tokens = provider.issue(user);
        LoginUser parsed = provider.parseAccess(tokens.getAccessToken());

        assertEquals("ITADMIN", parsed.getUsername());
        assertTrue(parsed.isSuperAdmin());
        assertEquals(List.of("GRPIT"), parsed.getGroups());
        assertEquals(30 * 60L, tokens.getExpiresIn());
        // refresh token 不能被当作 access token 使用
        assertThrows(Exception.class, () -> provider.parseAccess(tokens.getRefreshToken()));
    }

    @Test
    void acceptsTokenSignedByRotatedKey() {
        JwtTokenProvider oldProvider = provider("k2");
        JwtTokenProvider newProvider = provider("k1");

        // 两把密钥都在 key map 中，任何一把签发的 token 都能被解析
        TokenVO tokens = oldProvider.issue(new LoginUser("GRPFINUSER", List.of("GRPFIN"), false));
        assertEquals("GRPFINUSER", newProvider.parseRefresh(tokens.getRefreshToken()).getUsername());
    }
}
