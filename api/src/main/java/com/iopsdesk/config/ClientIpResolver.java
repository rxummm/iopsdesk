package com.iopsdesk.config;

import com.iopsdesk.module.auth.service.TrustedProxyMatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 统一的客户端 IP 口径（N-05）。
 *
 * <p>登录限流与审计此前各写一套：限流只在 TCP 来源命中可信代理时才读 XFF，
 * 审计却无条件信任 XFF，导致客户端伪造请求头即可污染审计。此类统一按
 * {@code app.auth.rate-limit.*} 配置解析，部署文档只需维护一份口径说明。
 */
@Component
public class ClientIpResolver {

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private final boolean forwardedHeaderMode;
    private final TrustedProxyMatcher trustedProxies;

    public ClientIpResolver(
            @Value("${app.auth.rate-limit.client-ip-source:remote-addr}") String clientIpSource,
            @Value("${app.auth.rate-limit.trusted-proxies:}") String trustedProxies) {
        String source = clientIpSource == null ? "" : clientIpSource.trim().toLowerCase();
        this.forwardedHeaderMode = "forwarded-header".equals(source);
        this.trustedProxies = TrustedProxyMatcher.parse(trustedProxies);
    }

    /** 直连返回 TCP 来源；反向代理且来源可信时，取 XFF 中从右往左第一个非可信地址。 */
    public String resolve(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (!forwardedHeaderMode || peer == null || peer.isBlank()) {
            return peer;
        }
        if (!trustedProxies.matches(peer)) {
            return peer;
        }
        String header = request.getHeader(FORWARDED_FOR);
        if (header == null || header.isBlank()) {
            return peer;
        }
        String[] hops = header.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].trim();
            if (!hop.isEmpty() && !trustedProxies.matches(hop)) {
                return hop;
            }
        }
        return peer;
    }
}
