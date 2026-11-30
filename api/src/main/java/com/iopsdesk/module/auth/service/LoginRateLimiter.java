package com.iopsdesk.module.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 登录接口的 IP 级限流。
 * <p>
 * 解决的场景：按用户名的失败锁定（{@code LOGIN_ATTEMPT}）挡不住「密码喷洒」——
 * 每个用户名试一次就换下一个，5 次阈值永远不会触发，却持续消耗 AS400 的 QMAXSIGN 余量。
 * <p>
 * <b>部署口径（必须二选一，启动日志会打印当前模式）：</b>
 * <ul>
 *   <li>直连部署 / 本地开发：{@code client-ip-source=remote-addr}（默认）。只信 TCP 来源地址，
 *       X-Forwarded-For 一律忽略，避免伪造来源绕过限流。</li>
 *   <li>反向代理部署（生产 IBM i 的 IHS 就是这种）：{@code client-ip-source=forwarded-header}
 *       + {@code trusted-proxies=<代理地址/CIDR>}。只有当 TCP 来源在可信名单里才读 XFF，
 *       并从右往左取第一个非可信地址作为真实客户端；名单为空时直接启动失败，
 *       不允许“信任所有人”的中间状态。</li>
 * </ul>
 * 配错模式的后果不对称：代理后仍用 remote-addr，全站会共用代理 IP 的额度（启动 WARN +
 * 首个高峰时检测到“同一来源连续成功登录”会打 ERROR）；直连却信 XFF，攻击者伪造头即可绕过限流。
 * <p>
 * 两档计数：每 IP 的请求次数（挡脚本洪泛）与每 IP 的失败次数（挡密码喷洒）。
 * 失败档不惩罚成功登录，所以办公网 NAT 后几十人同时登录不会互相挤占额度。
 */
@Slf4j
@Component
public class LoginRateLimiter {

    static final String SOURCE_REMOTE_ADDR = "remote-addr";
    static final String SOURCE_FORWARDED_HEADER = "forwarded-header";

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private final int maxAttemptsPerIp;
    private final int maxFailuresPerIp;
    private final long windowSeconds;
    private final boolean forwardedHeaderMode;
    private final TrustedProxyMatcher trustedProxies;
    private final int proxySuspectThreshold;

    private final Cache<String, AtomicInteger> attempts;
    private final Cache<String, AtomicInteger> failures;
    /** 仅 remote-addr 模式使用：识别“其实是代理部署但没配置”的情况 */
    private final Cache<String, AtomicInteger> successes;
    private final Cache<String, Boolean> proxyWarned;

    public LoginRateLimiter(@Value("${app.auth.rate-limit.max-attempts-per-ip:60}") int maxAttemptsPerIp,
                            @Value("${app.auth.rate-limit.max-failures-per-ip:10}") int maxFailuresPerIp,
                            @Value("${app.auth.rate-limit.window-seconds:60}") long windowSeconds,
                            @Value("${app.auth.rate-limit.client-ip-source:remote-addr}") String clientIpSource,
                            @Value("${app.auth.rate-limit.trusted-proxies:}") String trustedProxies,
                            @Value("${app.auth.rate-limit.proxy-suspect-threshold:10}") int proxySuspectThreshold) {
        if (maxAttemptsPerIp <= 0 || maxFailuresPerIp <= 0 || windowSeconds <= 0) {
            throw new IllegalArgumentException("app.auth.rate-limit 的阈值与窗口必须为正数");
        }
        String source = clientIpSource == null ? SOURCE_REMOTE_ADDR : clientIpSource.trim().toLowerCase();
        if (!SOURCE_REMOTE_ADDR.equals(source) && !SOURCE_FORWARDED_HEADER.equals(source)) {
            throw new IllegalArgumentException("app.auth.rate-limit.client-ip-source 只能是 "
                    + SOURCE_REMOTE_ADDR + " 或 " + SOURCE_FORWARDED_HEADER + "，当前为: " + clientIpSource);
        }
        this.forwardedHeaderMode = SOURCE_FORWARDED_HEADER.equals(source);
        this.trustedProxies = TrustedProxyMatcher.parse(trustedProxies);
        if (forwardedHeaderMode && trustedProxies.isEmpty()) {
            throw new IllegalStateException(
                    "登录限流配置不完整：client-ip-source=forwarded-header 时必须同时配置 "
                            + "app.auth.rate-limit.trusted-proxies（例如 IHS 与本服务同机时为 127.0.0.1/32）。"
                            + "否则任何客户端都能伪造 X-Forwarded-For 绕过限流。");
        }
        this.maxAttemptsPerIp = maxAttemptsPerIp;
        this.maxFailuresPerIp = maxFailuresPerIp;
        this.windowSeconds = windowSeconds;
        this.proxySuspectThreshold = Math.max(2, proxySuspectThreshold);
        this.attempts = cache();
        this.failures = cache();
        this.successes = cache();
        this.proxyWarned = Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(Duration.ofHours(1))
                .build();
    }

    private Cache<String, AtomicInteger> cache() {
        return Caffeine.newBuilder()
                // 一个 IP 一个条目；上限防止伪造来源把内存打满
                .maximumSize(10_000)
                .expireAfterWrite(Duration.ofSeconds(windowSeconds))
                .build();
    }

    /** 启动即把当前口径写进日志，避免“上线才发现所有人共用一个 IP 额度”。 */
    @PostConstruct
    void logPolicy() {
        if (forwardedHeaderMode) {
            log.info("登录限流：客户端 IP 取 X-Forwarded-For 中第一个非可信地址（TCP 来源必须在可信名单内），"
                    + "可信代理={}", trustedProxies.describe());
        } else {
            log.warn("登录限流：按 TCP 来源地址计数（client-ip-source=remote-addr），X-Forwarded-For 不信任。"
                    + "如果部署在反向代理后面（生产 IHS），所有人会共用代理 IP 的额度，"
                    + "请改为 client-ip-source=forwarded-header 并把代理地址写入 trusted-proxies。");
        }
        log.info("登录限流阈值：每 IP {} 次/{}s，其中失败 {} 次/{}s；同一 IP 连续成功登录 ≥{} 次将提示疑似代理部署",
                maxAttemptsPerIp, windowSeconds, maxFailuresPerIp, windowSeconds, proxySuspectThreshold);
    }

    /** 登录前置检查：计入一次尝试，并检查该 IP 近期的失败次数。 */
    public void check(HttpServletRequest request, String username) {
        String ip = clientIp(request);
        int attemptCount = attempts.get(ip, key -> new AtomicInteger()).incrementAndGet();
        if (attemptCount > maxAttemptsPerIp) {
            throw tooManyAttempts("请求次数", ip, attemptCount, username);
        }
        AtomicInteger failed = failures.getIfPresent(ip);
        if (failed != null && failed.get() >= maxFailuresPerIp) {
            throw tooManyAttempts("失败次数", ip, failed.get(), username);
        }
    }

    /** 登录失败后调用（用户名不存在、密码错、账号锁定都算）。超阈值后同 IP 会被拒绝一个窗口。 */
    public void recordFailure(HttpServletRequest request) {
        String ip = clientIp(request);
        int count = failures.get(ip, key -> new AtomicInteger()).incrementAndGet();
        if (count == maxFailuresPerIp) {
            log.warn("同一 IP 登录失败达到 {} 次/{}s，后续请求将被限流 ip={}", count, windowSeconds, ip);
        }
    }

    /**
     * 登录成功后调用。remote-addr 模式下，同一来源地址短时间内连续成功登录是“前面有代理”的强信号
     * （单人不会在一分钟内成功登录十几次），此时提示改配置，而不是把全站用户当成一个来源。
     */
    public void recordSuccess(HttpServletRequest request) {
        if (forwardedHeaderMode) {
            return;
        }
        String ip = clientIp(request);
        int count = successes.get(ip, key -> new AtomicInteger()).incrementAndGet();
        if (count >= proxySuspectThreshold) {
            warnOnce(ip, "疑似反向代理部署：同一来源地址 " + ip + " 在 " + windowSeconds + "s 内已有 "
                    + count + " 次成功登录，但 client-ip-source=remote-addr。"
                    + "登录限流会把全站用户算作同一个 IP（" + maxAttemptsPerIp + " 次/" + windowSeconds
                    + "s 会被整体限流）。请配置 client-ip-source=forwarded-header 与 trusted-proxies。");
        }
    }

    /**
     * 解析客户端地址。forwarded-header 模式下：
     * 1) TCP 来源不在可信名单 → 直接用它，XFF 完全忽略（防伪造）；
     * 2) 在名单内 → 从右往左跳过可信代理，第一个非可信跳即真实客户端（代理会把自己的地址追加在右侧）；
     * 3) 头缺失/全为空 → 退回 TCP 来源。
     */
    String clientIp(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (!forwardedHeaderMode || peer == null || peer.isBlank()) {
            return peer;
        }
        if (!trustedProxies.matches(peer)) {
            return peer;
        }
        String header = request.getHeader(FORWARDED_FOR);
        if (header == null || header.isBlank()) {
            // 代理没带 XFF：会退化成“所有人共用代理 IP 额度”，必须留痕
            warnOnce(peer, "可信代理 " + peer + " 转发的登录请求没有 X-Forwarded-For，真实客户端 IP 无法区分，"
                    + "登录限流会退化为按代理 IP 计数；请确认代理已开启 XFF（IHS: ProxyAddHeaders On）");
            return peer;
        }
        String[] hops = header.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].trim();
            if (hop.isEmpty()) {
                continue;
            }
            if (!trustedProxies.matches(hop)) {
                return hop;
            }
        }
        return peer;
    }

    /** 同一关键字的告警每小时最多一条，避免在高峰期限流时把日志刷满。 */
    private void warnOnce(String key, String message) {
        if (proxyWarned.getIfPresent(key) != null) {
            return;
        }
        proxyWarned.put(key, Boolean.TRUE);
        log.error(message);
    }

    private BusinessException tooManyAttempts(String dimension, String ip, int count, String username) {
        // 记下被拦时的用户名，排障时能区分“有人狂敲一个账号”和“一批账号被喷洒”
        log.warn("登录请求触发 IP 限流（{}）ip={} count={} window={}s username={}",
                dimension, ip, count, windowSeconds, username);
        return new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
    }
}
