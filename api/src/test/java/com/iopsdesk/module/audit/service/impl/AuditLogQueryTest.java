package com.iopsdesk.module.audit.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.audit.controller.AuditLogController;
import com.iopsdesk.module.audit.dto.AuditLogQuery;
import com.iopsdesk.module.audit.entity.AuditLog;
import com.iopsdesk.module.audit.mapper.AuditLogMapper;
import com.iopsdesk.module.audit.vo.AuditLogVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 审计查询回归：筛选真正下推、排序固定、分页参数生效、时间格式错误给 400，
 * 并且接口层只有 GET（审计只读，不允许通过接口改或删）。
 */
class AuditLogQueryTest {

    private AuditLogMapper mapper;
    private AuditLogServiceImpl service;

    /** LambdaQueryWrapper 需要实体的表信息缓存，独立单测里没有 MyBatis 容器。 */
    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                AuditLog.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(AuditLogMapper.class);
        service = new AuditLogServiceImpl(mapper);
    }

    private static AuditLog row() {
        AuditLog log = new AuditLog();
        log.setId(9L);
        log.setTraceId("trace-1");
        log.setUsername("INV1");
        log.setAction("LOGIN");
        log.setTarget("AUTH");
        log.setServer("US400CND");
        log.setIp("10.0.0.8");
        log.setResult("SUCCESS");
        log.setDetail("AuthController#login");
        log.setCreateTime(LocalDateTime.of(2026, 11, 29, 10, 0));
        return log;
    }

    private void stubOne() {
        Page<AuditLog> result = new Page<>(1, 20);
        result.setRecords(List.of(row()));
        result.setTotal(1);
        doReturn(result).when(mapper).selectPage(any(), any());
    }

    @SuppressWarnings("unchecked")
    private Wrapper<AuditLog> capturedWrapper() {
        ArgumentCaptor<Wrapper<AuditLog>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectPage(any(), captor.capture());
        return captor.getValue();
    }

    /** 绑定参数只存在于 AbstractWrapper 上。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Map<String, Object> params(Wrapper<AuditLog> wrapper) {
        return ((AbstractWrapper) wrapper).getParamNameValuePairs();
    }

    @Test
    void filtersAndFixedOrderingArePushedDown() {
        stubOne();
        LocalDateTime from = LocalDateTime.of(2026, 11, 1, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 11, 30, 23, 59, 59);

        PageResult<AuditLogVO> page = service.query(new AuditLogQuery(
                "  inv1 ", " login ", " us400cnd ", "trace-1",
                "2026-11-01T00:00:00", "2026-11-30T23:59:59", null, null));

        assertEquals(1, page.getRecords().size());
        assertEquals(1, page.getPage());
        assertEquals(20, page.getSize()); // 未传 size 时默认 20
        assertEquals("INV1", page.getRecords().get(0).getUsername());
        assertEquals("US400CND", page.getRecords().get(0).getServer());

        Wrapper<AuditLog> wrapper = capturedWrapper();
        String sql = wrapper.getSqlSegment().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("username like"), sql);
        assertTrue(sql.contains("action like"), sql);
        assertTrue(sql.contains("server ="), sql);
        assertTrue(sql.contains("trace_id like"), sql);
        assertTrue(sql.contains("create_time >="), sql);
        assertTrue(sql.contains("create_time <="), sql);
        // 无 ORDER BY 的 LIMIT 分页在审计量增长后会重复/漏行
        assertTrue(sql.contains("order by create_time desc"), sql);
        assertTrue(sql.contains("id desc"), sql);

        // LIKE 参数需去掉首尾空格再包通配符；LPAR/动作统一大写后再比较
        assertTrue(params(wrapper).containsValue("%INV1%"), params(wrapper).toString());
        assertTrue(params(wrapper).containsValue("%LOGIN%"), params(wrapper).toString());
        assertTrue(params(wrapper).containsValue("US400CND"), params(wrapper).toString());
        assertTrue(params(wrapper).containsValue("%trace-1%"), params(wrapper).toString());
        assertTrue(params(wrapper).containsValue(from), params(wrapper).toString());
        assertTrue(params(wrapper).containsValue(to), params(wrapper).toString());
    }

    @Test
    void blankFiltersAreIgnoredAndPagingIsApplied() {
        stubOne();

        PageResult<AuditLogVO> page = service.query(new AuditLogQuery(
                "  ", "", null, "   ", null, "  ", 3, 50));

        assertEquals(3, page.getPage());
        assertEquals(50, page.getSize());

        ArgumentCaptor<IPage<AuditLog>> pageCaptor = ArgumentCaptor.forClass(IPage.class);
        verify(mapper).selectPage(pageCaptor.capture(), any());
        assertEquals(3, pageCaptor.getValue().getCurrent());
        assertEquals(50, pageCaptor.getValue().getSize());

        Wrapper<AuditLog> wrapper = capturedWrapper();
        String sql = wrapper.getSqlSegment().toLowerCase(Locale.ROOT);
        assertFalse(sql.contains("username"), sql);
        assertFalse(sql.contains("action like"), sql);
        assertFalse(sql.contains("trace_id"), sql);
        // 只允许残留 ORDER BY，不能有范围条件
        assertFalse(sql.contains("create_time >="), sql);
        assertFalse(sql.contains("create_time <="), sql);
        assertTrue(params(wrapper).isEmpty(), params(wrapper).toString());
    }

    @Test
    void malformedTimeBoundaryIsBadRequest() {
        BusinessException ex = assertThrows(BusinessException.class, () -> service.query(
                new AuditLogQuery(null, null, null, null, "2026/11/01", null, null, null)));

        assertEquals(ErrorCode.BAD_REQUEST.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("from"));
        verify(mapper, never()).selectPage(any(), any());
    }

    @Test
    void controllerExposesReadEndpointOnly() {
        for (Method method : AuditLogController.class.getDeclaredMethods()) {
            assertNotNull(method.getAnnotation(GetMapping.class), method.getName() + " 应为 GET");
            assertNull(method.getAnnotation(PostMapping.class), "审计接口不允许写入");
            assertNull(method.getAnnotation(PutMapping.class), "审计接口不允许修改");
            assertNull(method.getAnnotation(DeleteMapping.class), "审计接口不允许删除");
        }
    }
}
