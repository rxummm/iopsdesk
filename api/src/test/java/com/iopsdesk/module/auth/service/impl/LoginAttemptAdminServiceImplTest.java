package com.iopsdesk.module.auth.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import com.iopsdesk.config.SqlDialect;
import com.iopsdesk.module.auth.entity.LoginAttempt;
import com.iopsdesk.module.auth.mapper.LoginAttemptMapper;
import com.iopsdesk.module.auth.vo.LoginAttemptVO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 登录锁定的管理侧语义：锁定状态由服务端判定，解锁必须按规范化的用户名。 */
class LoginAttemptAdminServiceImplTest {

    static {
        // LambdaQueryWrapper 需要实体元数据，纯单测下不会自动初始化（无 Spring 上下文）
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), LoginAttempt.class);
    }

    private final LoginAttemptMapper mapper = mock(LoginAttemptMapper.class);
    private final LoginAttemptAdminServiceImpl service =
            new LoginAttemptAdminServiceImpl(mapper, new SqlDialect(true));

    @Test
    void listMarksOnlyFutureLockAsLocked() {
        LoginAttempt locked = attempt("USER1", 5, LocalDateTime.now().plusMinutes(10));
        LoginAttempt counted = attempt("USER2", 2, null);
        LoginAttempt stale = attempt("USER3", 5, LocalDateTime.now().minusMinutes(1));
        when(mapper.selectList(any())).thenReturn(List.of(locked, counted, stale));

        List<LoginAttemptVO> rows = service.list();

        assertEquals(3, rows.size());
        assertTrue(rows.get(0).getLocked());
        assertFalse(rows.get(1).getLocked(), "只计次未锁定的账号不应显示为锁定");
        assertFalse(rows.get(2).getLocked(), "锁定时间已过的账号不应显示为锁定");
    }

    /** AS400 上线后管理页行数限制必须改成 FETCH FIRST，不能把 LIMIT 打到 Db2。 */
    @Test
    void db2DialectUsesFetchFirst() {
        LoginAttemptAdminServiceImpl db2 = new LoginAttemptAdminServiceImpl(mapper, new SqlDialect(false));
        when(mapper.selectList(any())).thenReturn(List.of());

        db2.list();

        ArgumentCaptor<Wrapper<LoginAttempt>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("FETCH FIRST 200 ROWS ONLY"), sql);
        assertFalse(sql.contains("LIMIT"), sql);
    }

    @Test
    void unlockNormalizesUsernameAndReportsWhetherRowExisted() {
        when(mapper.delete(nullable(Wrapper.class))).thenReturn(1);

        assertTrue(service.unlock(" user1 "));

        ArgumentCaptor<Wrapper<LoginAttempt>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).delete(captor.capture());
        // 参数是懒加载的：先生成 SQL 片段，值才会写进参数表（仅 toString 看不到具体值）
        captor.getValue().getSqlSegment();
        @SuppressWarnings("rawtypes")
        java.util.Collection<Object> values =
                ((AbstractWrapper) captor.getValue()).getParamNameValuePairs().values();
        // 登录时用户名已大写，解锁必须同样大写，否则删不到行（大小写不敏感只靠库的排序规则并不可靠）
        assertTrue(values.contains("USER1"), values.toString());
        assertFalse(values.contains("user1"), values.toString());
    }

    @Test
    void unlockReportsFalseWhenNothingMatched() {
        when(mapper.delete(nullable(Wrapper.class))).thenReturn(0);

        assertFalse(service.unlock("NOBODY"));
    }

    @Test
    void blankUsernameIsRejectedWithoutTouchingDatabase() {
        assertFalse(service.unlock("  "));

        verify(mapper, never()).delete(any());
    }

    private LoginAttempt attempt(String username, int failCount, LocalDateTime lockedUntil) {
        LoginAttempt attempt = new LoginAttempt();
        attempt.setUsername(username);
        attempt.setFailCount(failCount);
        attempt.setLockedUntil(lockedUntil);
        attempt.setUpdateTime(LocalDateTime.now());
        return attempt;
    }
}
