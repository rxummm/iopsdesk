package com.iopsdesk.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ibmi（生产）profile 的启动自检：配置没准备好就直接拒绝启动。
 * <p>
 * 这三项的共同点是"配错了不会报错，只会悄悄用错的行为跑起来"：
 * <ul>
 *   <li>{@code app.fake-mode=true}：登录改为校验 MySQL 的 {@code FAKE_USER} 表，
 *       真实 AS400 账号体系被绕过（而 {@code application.yml} 里默认就是 true）；</li>
 *   <li>{@code app.cors.allowed-origins} 仍是 localhost：生产前端域名被浏览器拦，
 *       排查起来像"后端挂了"；</li>
 *   <li>{@code app.cookie.secure=false}：Cookie 可在 HTTP 明文传输，等于把令牌暴露在链路上。</li>
 * </ul>
 * 放在 {@link InitializingBean} 而不是 {@code ApplicationRunner}：后者在 Tomcat 已监听之后才执行，
 * 会出现"端口开了又立刻退出"的假象；这里让上下文刷新阶段就失败。
 * 非 ibmi profile（本地、测试）完全不受影响。
 */
@Slf4j
@Component
public class ProductionConfigGuard implements InitializingBean {

    static final String PROD_PROFILE = "ibmi";

    private final Environment env;

    public ProductionConfigGuard(Environment env) {
        this.env = env;
    }

    @Override
    public void afterPropertiesSet() {
        if (!env.acceptsProfiles(Profiles.of(PROD_PROFILE))) {
            return;
        }
        List<String> problems = new ArrayList<>();

        if (env.getProperty("app.fake-mode", Boolean.class, true)) {
            problems.add("app.fake-mode=true → 生产会用 MySQL 模拟账号（FAKE_USER）校验密码；"
                    + "请设置 FAKE_MODE=false（application-ibmi.yml 默认已是 false）");
        }
        if (!env.getProperty("app.cookie.secure", Boolean.class, true)) {
            problems.add("app.cookie.secure=false → 令牌 Cookie 会在 HTTP 明文传输；"
                    + "生产必须 COOKIE_SECURE=true 并走 HTTPS");
        }
        String cors = env.getProperty("app.cors.allowed-origins", "");
        if (hasLocalOrigin(cors)) {
            problems.add("app.cors.allowed-origins 仍包含本地地址/通配: " + cors
                    + " → 请用 CORS_ALLOWED_ORIGINS=<真实前端域名>（例如 https://iops.example.com）");
        }

        if (!problems.isEmpty()) {
            String detail = String.join("；", problems);
            log.error("ibmi profile 启动自检未通过，拒绝启动：{}", detail);
            throw new IllegalStateException("ibmi profile 配置未就绪，拒绝启动：" + detail);
        }

        // 限流口径配错不会让服务起不来，但会让全站共用代理 IP 的额度，这里只告警不阻断。
        if ("remote-addr".equalsIgnoreCase(env.getProperty("app.auth.rate-limit.client-ip-source", ""))) {
            log.warn("启动自检提醒：登录限流按 TCP 来源地址计数，但 ibmi 部署在 IHS 反向代理后面，"
                    + "建议改为 client-ip-source=forwarded-header 并配置 trusted-proxies");
        }
        log.info("ibmi profile 启动自检通过：fake-mode=false、cookie.secure=true、CORS 已收敛到真实域名");
    }

    /** localhost / 127.x / 0.0.0.0 / [::1] / 纯通配都视为“没收敛”。 */
    private boolean hasLocalOrigin(String cors) {
        if (cors == null || cors.isBlank()) {
            return true;
        }
        for (String part : cors.split(",")) {
            String value = part.trim().toLowerCase(Locale.ROOT);
            if (value.isEmpty()) {
                continue;
            }
            String host = value.replaceFirst("^[a-z][a-z0-9+.-]*://", "");
            if (host.equals("*") || host.startsWith("*.") || host.startsWith("localhost")
                    || host.startsWith("127.") || host.startsWith("0.0.0.0") || host.startsWith("[::1]")) {
                return true;
            }
        }
        return false;
    }
}
