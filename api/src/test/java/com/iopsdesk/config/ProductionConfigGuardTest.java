package com.iopsdesk.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ibmi profile 只允许“真账号 + 真域名 + Secure Cookie”这一种组合。 */
class ProductionConfigGuardTest {

    private static MockEnvironment ibmi() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("ibmi");
        return env;
    }

    private static MockEnvironment valid() {
        MockEnvironment env = ibmi();
        env.setProperty("app.fake-mode", "false");
        env.setProperty("app.cookie.secure", "true");
        env.setProperty("app.cors.allowed-origins", "https://iops.example.com");
        return env;
    }

    @Test
    void fakeModeBlocksStartup() {
        MockEnvironment env = valid();
        env.setProperty("app.fake-mode", "true");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new ProductionConfigGuard(env).afterPropertiesSet());

        assertTrue(ex.getMessage().contains("FAKE_MODE"), ex.getMessage());
    }

    @Test
    void localhostCorsBlocksStartup() {
        MockEnvironment env = valid();
        env.setProperty("app.cors.allowed-origins", "http://localhost:[*],http://127.0.0.1:[*]");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new ProductionConfigGuard(env).afterPropertiesSet());

        assertTrue(ex.getMessage().contains("CORS_ALLOWED_ORIGINS"), ex.getMessage());
    }

    @Test
    void matchingAllOriginsIsNotTreatedAsConverged() {
        MockEnvironment env = valid();
        env.setProperty("app.cors.allowed-origins", "*");

        assertThrows(IllegalStateException.class, () -> new ProductionConfigGuard(env).afterPropertiesSet());
    }

    @Test
    void insecureCookieBlocksStartup() {
        MockEnvironment env = valid();
        env.setProperty("app.cookie.secure", "false");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new ProductionConfigGuard(env).afterPropertiesSet());

        assertTrue(ex.getMessage().contains("COOKIE_SECURE"), ex.getMessage());
    }

    @Test
    void allProblemsAreReportedTogether() {
        MockEnvironment env = ibmi();
        env.setProperty("app.fake-mode", "true");
        env.setProperty("app.cookie.secure", "false");
        env.setProperty("app.cors.allowed-origins", "http://localhost:5173");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new ProductionConfigGuard(env).afterPropertiesSet());

        // 一次把三个问题都列出来，避免改一个重启一次
        assertTrue(ex.getMessage().contains("FAKE_MODE"), ex.getMessage());
        assertTrue(ex.getMessage().contains("COOKIE_SECURE"), ex.getMessage());
        assertTrue(ex.getMessage().contains("CORS_ALLOWED_ORIGINS"), ex.getMessage());
    }

    @Test
    void validProductionConfigPasses() {
        assertDoesNotThrow(() -> new ProductionConfigGuard(valid()).afterPropertiesSet());
    }

    @Test
    void nonProductionProfilesAreNotChecked() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("app.fake-mode", "true");
        env.setProperty("app.cookie.secure", "false");
        env.setProperty("app.cors.allowed-origins", "http://localhost:[*]");

        assertDoesNotThrow(() -> new ProductionConfigGuard(env).afterPropertiesSet(),
                "本地/联调如果也被拦，等于把开发环境锁死");
    }
}
