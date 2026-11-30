package com.iopsdesk.module.auth.service;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 可信反向代理的地址白名单匹配：IPv4 单地址 / IPv4 CIDR / IPv6 字面量。
 * <p>
 * 只有“TCP 来源地址本身在名单里”才允许读 X-Forwarded-For，否则任何直连客户端
 * 都能自己写一个 XFF 头来绕过限流（伪造来源 = 无限额度）。
 * 配置写错（域名、非法掩码）在启动时直接抛错，不要等到线上才静默失效。
 */
public final class TrustedProxyMatcher {

    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$");

    private final List<Rule> rules;

    private TrustedProxyMatcher(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    /** 逗号分隔；空白项忽略。非法项抛 IllegalArgumentException（启动失败比静默忽略好）。 */
    public static TrustedProxyMatcher parse(String raw) {
        List<Rule> rules = new ArrayList<>();
        if (raw != null) {
            for (String token : raw.split(",")) {
                String value = token.trim();
                if (!value.isEmpty()) {
                    rules.add(parseRule(value));
                }
            }
        }
        return new TrustedProxyMatcher(rules);
    }

    boolean isEmpty() {
        return rules.isEmpty();
    }

    String describe() {
        return rules.isEmpty() ? "(未配置)" : rules.stream().map(rule -> rule.source).toList().toString();
    }

    public boolean matches(String address) {
        byte[] bytes = toBytes(address);
        if (bytes == null) {
            return false;
        }
        for (Rule rule : rules) {
            if (rule.contains(bytes)) {
                return true;
            }
        }
        return false;
    }

    private static Rule parseRule(String value) {
        String address = value;
        int prefixBits = -1;
        int slash = value.lastIndexOf('/');
        if (slash > 0) {
            address = value.substring(0, slash);
            try {
                prefixBits = Integer.parseInt(value.substring(slash + 1).trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "app.auth.rate-limit.trusted-proxies 的掩码不是数字: " + value, e);
            }
        }
        byte[] network = toBytes(address);
        if (network == null) {
            throw new IllegalArgumentException(
                    "app.auth.rate-limit.trusted-proxies 含无法解析的地址: " + value
                            + "（只支持 IPv4 / IPv4 CIDR / IPv6 字面量，不支持主机名）");
        }
        int maxBits = network.length * 8;
        int bits = prefixBits < 0 ? maxBits : prefixBits;
        if (bits < 0 || bits > maxBits) {
            throw new IllegalArgumentException(
                    "app.auth.rate-limit.trusted-proxies 的掩码超出范围: " + value + "（0-" + maxBits + "）");
        }
        return new Rule(network, bits, value);
    }

    private static byte[] toBytes(String address) {
        if (address == null) {
            return null;
        }
        String value = address.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            if (end < 0) {
                return null;
            }
            value = value.substring(1, end);
        }
        Matcher ipv4 = IPV4.matcher(value);
        if (ipv4.matches()) {
            byte[] bytes = new byte[4];
            for (int i = 0; i < 4; i++) {
                int part = Integer.parseInt(ipv4.group(i + 1));
                if (part > 255) {
                    return null;
                }
                bytes[i] = (byte) part;
            }
            return bytes;
        }
        // 含冒号才当作 IPv6 字面量；避免 InetAddress 对主机名做 DNS 解析
        if (value.indexOf(':') < 0) {
            return null;
        }
        try {
            return InetAddress.getByName(value).getAddress();
        } catch (Exception e) {
            return null;
        }
    }

    private static final class Rule {

        private final byte[] network;
        private final int prefixBits;
        private final String source;

        private Rule(byte[] network, int prefixBits, String source) {
            this.network = network;
            this.prefixBits = prefixBits;
            this.source = source;
        }

        private boolean contains(byte[] address) {
            if (address.length != network.length) {
                return false;
            }
            int fullBytes = prefixBits / 8;
            for (int i = 0; i < fullBytes; i++) {
                if (address[i] != network[i]) {
                    return false;
                }
            }
            int remainingBits = prefixBits % 8;
            if (remainingBits == 0) {
                return true;
            }
            int mask = 0xFF << (8 - remainingBits);
            return (address[fullBytes] & mask) == (network[fullBytes] & mask);
        }
    }
}
