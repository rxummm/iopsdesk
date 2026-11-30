package com.iopsdesk.config;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.iopsdesk.config.datasource.As400Servers;
import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.access.mapper.AccessApproverMapper;
import com.iopsdesk.module.access.mapper.AccessGrantMapper;
import com.iopsdesk.module.access.mapper.AccessRequestMapper;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import com.iopsdesk.module.menu.service.GroupQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 启动韧性：一台非默认 LPAR 连不上，不能让整套服务起不来；
 * 默认 LPAR 出错仍然必须拒绝启动（它是开发/演示基线）。
 */
class PermissionConsistencyCheckerTest {

    private MenuPermissionMapper menuMapper;
    private PermissionConsistencyChecker checker;

    @BeforeEach
    void setUp() {
        menuMapper = mock(MenuPermissionMapper.class);
        AccessGrantMapper grantMapper = mock(AccessGrantMapper.class);
        when(grantMapper.selectList(any())).thenReturn(List.of());
        AccessApproverMapper approverMapper = mock(AccessApproverMapper.class);
        when(approverMapper.selectList(any())).thenReturn(List.of());
        AccessRequestMapper requestMapper = mock(AccessRequestMapper.class);
        when(requestMapper.selectCount(any())).thenReturn(0L);
        GroupQueryService groupQueryService = mock(GroupQueryService.class);
        when(groupQueryService.allGroups()).thenReturn(List.of());

        As400Servers servers = mock(As400Servers.class);
        when(servers.getServers()).thenReturn(List.of("US400CNA", "US400CND"));
        when(servers.getDefaultServer()).thenReturn("US400CND");

        checker = new PermissionConsistencyChecker(List.of(), menuMapper, grantMapper,
                approverMapper, requestMapper, groupQueryService, servers);
    }

    /** 指定 LPAR 查菜单时抛连接异常，模拟该库不可达。 */
    private void failOn(String server) {
        when(menuMapper.selectList(nullable(Wrapper.class)))
                .thenAnswer(invocation -> {
                    if (server.equals(ServerContextHolder.get())) {
                        throw new IllegalStateException("connection refused: " + server);
                    }
                    return List.of();
                });
    }

    @Test
    void nonDefaultServerFailureDoesNotBlockStartup() {
        failOn("US400CNA");

        assertDoesNotThrow(() -> checker.run(null));
    }

    @Test
    void defaultServerFailureStillBlocksStartup() {
        failOn("US400CND");

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> checker.run(null));

        assertTrue(ex.getMessage().contains("US400CND"), ex.getMessage());
    }
}
