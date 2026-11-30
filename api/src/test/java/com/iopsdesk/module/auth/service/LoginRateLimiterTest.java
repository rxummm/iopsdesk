package com.iopsdesk.module.auth.service;

import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 登录 IP 限流：阈值、按 IP 隔离、失败档不惩罚成功登录、代理模式下 XFF 的可信边界。 */
class LoginRateLimiterTest {

    private static MockHttpServletRequest request(String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(ip);
        return request;
    }

    private static MockHttpServletRequest proxied(String peer, String forwardedFor) {
        MockHttpServletRequest request = request(peer);
        request.addHeader("X-Forwarded-For", forwardedFor);
        return request;
    }

    @Test
    void blocksAfterMaxAttemptsFromSameIp() {
        LoginRateLimiter limiter = new LoginRateLimiter(3, 5, 60, "remote-addr", "", 10);
        MockHttpServletRequest first = request("10.0.0.1");

        limiter.check(first, "USER1");
        limiter.check(first, "USER1");
        limiter.check(first, "USER1");

        BusinessException ex = assertThrows(BusinessException.class, () -> limiter.check(first, "USER1"));
        assertEquals(ErrorCode.TOO_MANY_REQUESTS.getCode(), ex.getCode());
    }

    @Test
    void countsAreIsolatedPerIp() {
        LoginRateLimiter limiter = new LoginRateLimiter(1, 5, 60, "remote-addr", "", 10);
        limiter.check(request("10.0.0.1"), "USER1");

        assertDoesNotThrow(() -> limiter.check(request("10.0.0.2"), "USER1"),
                "一个 IP 用满额度不能影响其他来源");
    }

    @Test
    void failuresFromOneIpBlockFurtherAttemptsEvenBelowAttemptCap() {
        LoginRateLimiter limiter = new LoginRateLimiter(100, 2, 60, "remote-addr", "", 10);
        MockHttpServletRequest attempt = request("10.0.0.1");

        limiter.check(attempt, "USER1");
        limiter.recordFailure(attempt);
        limiter.check(attempt, "USER2");
        limiter.recordFailure(attempt);

        // 密码喷洒：换了用户名也要被挡住，这正是按用户名锁定挡不住的部分
        assertThrows(BusinessException.class, () -> limiter.check(attempt, "USER3"));
    }

    @Test
    void successfulLoginsDoNotConsumeFailureBudget() {
        LoginRateLimiter limiter = new LoginRateLimiter(100, 2, 60, "remote-addr", "", 10);
        MockHttpServletRequest officeNat = request("203.0.113.7");

        for (int i = 0; i < 8; i++) {
            limiter.check(officeNat, "USER" + i);
            limiter.recordSuccess(officeNat);
        }

        // 办公网 NAT 后多人同时登录：成功登录不占失败额度，不会被整体限流
        assertDoesNotThrow(() -> limiter.check(officeNat, "USER42"));
    }

    @Test
    void forwardedHeaderIsIgnoredWhenPeerIsNotATrustedProxy() {
        LoginRateLimiter limiter = new LoginRateLimiter(100, 5, 60, "forwarded-header", "127.0.0.1/32", 10);
        MockHttpServletRequest spoofed = proxied("203.0.113.9", "1.2.3.4");

        // 直连客户端自己写 XFF：必须被忽略，否则伪造来源即可刷新额度
        assertEquals("203.0.113.9", limiter.clientIp(spoofed));

        MockHttpServletRequest spoofedAgain = proxied("203.0.113.9", "9.9.9.9");
        assertEquals(limiter.clientIp(spoofed), limiter.clientIp(spoofedAgain));
    }

    @Test
    void forwardedHeaderTakesRightmostUntrustedHop() {
        LoginRateLimiter limiter = new LoginRateLimiter(100, 5, 60, "forwarded-header", "127.0.0.1/32", 10);

        // 代理会把自己的来源地址追加在最右边；左边那段可能是客户端伪造的
        assertEquals("5.5.5.5", limiter.clientIp(proxied("127.0.0.1", "6.6.6.6, 5.5.5.5")));
    }

    @Test
    void forwardedHeaderSkipsTrustedHops() {
        LoginRateLimiter limiter = new LoginRateLimiter(100, 5, 60, "forwarded-header",
                "127.0.0.1/32,10.0.0.0/8", 10);

        assertEquals("9.9.9.9", limiter.clientIp(proxied("127.0.0.1", "6.6.6.6, 9.9.9.9, 10.1.2.3")));
    }

    @Test
    void forwardedHeaderFallsBackToPeerWhenHeaderMissing() {
        LoginRateLimiter limiter = new LoginRateLimiter(100, 5, 60, "forwarded-header", "127.0.0.1/32", 10);

        assertEquals("127.0.0.1", limiter.clientIp(request("127.0.0.1")));
    }

    @Test
    void forwardedHeaderModeWithoutTrustedProxiesFailsFast() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new LoginRateLimiter(100, 5, 60, "forwarded-header", "", 10));

        assertEquals(true, ex.getMessage().contains("trusted-proxies"));
    }

    @Test
    void unknownClientIpSourceIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new LoginRateLimiter(100, 5, 60, "xff", "127.0.0.1", 10));
    }

    @Test
    void forwardingThroughTrustedProxyIsolatesEndUsers() {
        LoginRateLimiter limiter = new LoginRateLimiter(1, 5, 60, "forwarded-header", "127.0.0.1/32", 10);

        limiter.check(proxied("127.0.0.1", "1.2.3.4"), "USER1");

        assertDoesNotThrow(() -> limiter.check(proxied("127.0.0.1", "5.6.7.8"), "USER2"),
                "代理后的不同用户必须各自计数，不能共用代理 IP 的额度");
        assertThrows(BusinessException.class,
                () -> limiter.check(proxied("127.0.0.1", "1.2.3.4"), "USER1"));
    }
}
