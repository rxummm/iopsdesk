package com.iopsdesk.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 登录限流的“部署口径”是配置项，不是口头约定：这里把它钉住。
 * <p>
 * 生产跑在 IHS 反向代理后面（见 docs/iOPSDesk-DEPLOYMENT.md 第 1 节），
 * 所以 ibmi profile 必须是 forwarded-header + 可信回环代理；默认 profile 保持
 * remote-addr（直连），并且不能默默信任 X-Forwarded-For。
 * 同时这个测试会真正解析两个 yml，能拦住缩进/结构写错。
 */
class LoginRateLimitConfigTest {

    private static final String PREFIX = "app.auth.rate-limit.";
    private static final Pattern IP_LITERAL = Pattern.compile("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");

    @Test
    void defaultProfileOnlyTrustsTcpPeerAddress() throws IOException {
        String source = property("application.yml", PREFIX + "client-ip-source");
        String trusted = property("application.yml", PREFIX + "trusted-proxies");

        assertTrue(source.contains("remote-addr"), "默认（本地/直连）必须按 TCP 来源地址计数，实际: " + source);
        assertFalse(IP_LITERAL.matcher(trusted).find(),
                "默认不允许预先信任任何代理地址，实际: " + trusted);
    }

    @Test
    void ibmiProfileResolvesRealClientBehindIhs() throws IOException {
        String source = property("application-ibmi.yml", PREFIX + "client-ip-source");
        String trusted = property("application-ibmi.yml", PREFIX + "trusted-proxies");

        assertTrue(source.contains("forwarded-header"),
                "生产 IHS 反代下必须解析 XFF，否则全站共用一个 IP 的额度，实际: " + source);
        assertTrue(trusted.contains("127.0.0.1/32"),
                "IHS 与本服务同机时可信代理是回环地址（可用环境变量覆盖），实际: " + trusted);
    }

    @Test
    void thresholdsAreConfiguredWithSaneDefaults() throws IOException {
        String attempts = property("application.yml", PREFIX + "max-attempts-per-ip");
        String failures = property("application.yml", PREFIX + "max-failures-per-ip");

        assertTrue(attempts.contains(":60}"), "每 IP 请求上限默认 60/分钟，实际: " + attempts);
        assertTrue(failures.contains(":10}"), "每 IP 失败上限默认 10/分钟，实际: " + failures);
    }

    /** YamlPropertySourceLoader 会把嵌套结构展开成点分键，顺带验证 YAML 语法。 */
    private String property(String resource, String key) throws IOException {
        List<PropertySource<?>> layers = new YamlPropertySourceLoader()
                .load(resource, new ClassPathResource(resource));
        for (PropertySource<?> layer : layers) {
            Object value = layer.getProperty(key);
            if (value != null) {
                return String.valueOf(value);
            }
        }
        throw new AssertionError(resource + " 缺少配置项: " + key);
    }
}
