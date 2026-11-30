package com.iopsdesk.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** N-05：审计与限流共用同一套真实客户端 IP 口径，伪造 XFF 不能生效。 */
class ClientIpResolverTest {

    @Test
    void remoteAddrModeIgnoresForwardedHeader() {
        ClientIpResolver resolver = new ClientIpResolver("remote-addr", "");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.10");
        request.addHeader("X-Forwarded-For", "1.2.3.4");
        assertEquals("203.0.113.10", resolver.resolve(request));
    }

    @Test
    void trustedProxyUsesFirstNonTrustedHop() {
        ClientIpResolver resolver = new ClientIpResolver("forwarded-header", "127.0.0.1/32");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "1.2.3.4, 127.0.0.1");
        assertEquals("1.2.3.4", resolver.resolve(request));
    }

    @Test
    void untrustedPeerCannotForgeForwardedHeader() {
        ClientIpResolver resolver = new ClientIpResolver("forwarded-header", "127.0.0.1/32");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.10");
        request.addHeader("X-Forwarded-For", "1.2.3.4");
        assertEquals("203.0.113.10", resolver.resolve(request));
    }
}
