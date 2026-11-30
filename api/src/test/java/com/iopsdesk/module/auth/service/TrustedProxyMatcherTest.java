package com.iopsdesk.module.auth.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 可信代理名单：只接受 IP / CIDR，配置错误在启动时炸掉，而不是静默失效。 */
class TrustedProxyMatcherTest {

    @Test
    void matchesSingleAddressAndMixedList() {
        TrustedProxyMatcher matcher = TrustedProxyMatcher.parse("127.0.0.1, 10.0.0.0/8");

        assertTrue(matcher.matches("127.0.0.1"));
        assertTrue(matcher.matches("10.255.1.9"));
        assertFalse(matcher.matches("127.0.0.2"));
        assertFalse(matcher.matches("11.0.0.1"));
    }

    @Test
    void respectsPrefixBoundaries() {
        TrustedProxyMatcher matcher = TrustedProxyMatcher.parse("192.168.1.0/24");

        assertTrue(matcher.matches("192.168.1.0"));
        assertTrue(matcher.matches("192.168.1.255"));
        assertFalse(matcher.matches("192.168.2.0"));
        assertFalse(matcher.matches("192.168.0.255"));
    }

    @Test
    void matchesIpv6Literal() {
        TrustedProxyMatcher matcher = TrustedProxyMatcher.parse("::1");

        assertTrue(matcher.matches("::1"));
        assertTrue(matcher.matches("0:0:0:0:0:0:0:1"));
        assertFalse(matcher.matches("::2"));
    }

    @Test
    void emptyListMatchesNothing() {
        TrustedProxyMatcher matcher = TrustedProxyMatcher.parse("  ");

        assertTrue(matcher.isEmpty());
        assertFalse(matcher.matches("127.0.0.1"));
    }

    @Test
    void unparsableEntriesFailFast() {
        // 主机名会被 DNS 解析成随机 IP，静默接受等于随机信任，必须拒绝
        assertThrows(IllegalArgumentException.class, () -> TrustedProxyMatcher.parse("proxy.local"));
        assertThrows(IllegalArgumentException.class, () -> TrustedProxyMatcher.parse("10.0.0.0/33"));
        assertThrows(IllegalArgumentException.class, () -> TrustedProxyMatcher.parse("10.0.0.0/abc"));
        assertThrows(IllegalArgumentException.class, () -> TrustedProxyMatcher.parse("10.0.0.256"));
    }
}
