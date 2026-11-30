package com.iopsdesk.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** N-02：生产 profile 是 ibmi，旧的 prod 守卫必须真正生效。 */
class StartupSecurityGuardTest {

    private static StartupSecurityGuard guard(String profile, boolean fake,
                                              String url, String username, String password) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profile);
        StartupSecurityGuard guard = new StartupSecurityGuard(env);
        ReflectionTestUtils.setField(guard, "fakeMode", fake);
        ReflectionTestUtils.setField(guard, "mysqlUrl", url);
        ReflectionTestUtils.setField(guard, "mysqlUsername", username);
        ReflectionTestUtils.setField(guard, "mysqlPassword", password);
        return guard;
    }

    @Test
    void ibmiProfileRejectsDefaultRootPassword() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("ibmi", false, "jdbc:mysql://10.1.1.30:3306", "iopsdesk", "root").verify());
        assertTrue(ex.getMessage().contains("MYSQL_PASSWORD"), ex.getMessage());
    }

    @Test
    void ibmiProfileRejectsMissingMysqlAccount() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("ibmi", false, "", "", "").verify());
        assertTrue(ex.getMessage().contains("MYSQL_URL"), ex.getMessage());
        assertTrue(ex.getMessage().contains("MYSQL_USERNAME"), ex.getMessage());
    }

    @Test
    void ibmiProfileAcceptsDedicatedAccount() {
        assertDoesNotThrow(() -> guard("ibmi", false,
                "jdbc:mysql://10.1.1.30:3306", "iopsdesk", "StrongPass123").verify());
    }

    @Test
    void localProfileIsNotBlocked() {
        assertDoesNotThrow(() -> guard("default", true, "", "", "root").verify());
    }
}
