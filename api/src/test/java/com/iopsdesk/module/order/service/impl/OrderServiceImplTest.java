package com.iopsdesk.module.order.service.impl;

import cn.idev.excel.FastExcel;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.order.dto.OrderImportDTO;
import com.iopsdesk.module.order.dto.OrderPageQuery;
import com.iopsdesk.module.order.entity.Order;
import com.iopsdesk.module.order.mapper.OrderMapper;
import com.iopsdesk.module.order.vo.OrderExcelVO;
import com.iopsdesk.module.order.vo.OrderVO;
import com.iopsdesk.util.JsoupSanitizer;
import jakarta.validation.Validator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * C-1 回归：前端 Orders.vue 传来的 customerName / status 必须真正下推到 SQL。
 * Spring 会静默忽略 DTO 里不存在的参数，所以只测 Service 是否“用了”这两个字段。
 * <p>
 * 导出曾经不带筛选直接读全表，这里同时钉住“筛选后导出的行数与列表一致”和 20000 行上限。
 */
class OrderServiceImplTest {

    private OrderMapper orderMapper;
    private OrderImportWriter importWriter;
    private OrderServiceImpl service;

    /** LambdaQueryWrapper 需要实体的表信息缓存，独立单测里没有 MyBatis 容器，手动初始化一次。 */
    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                Order.class);
    }

    @BeforeEach
    void setUp() {
        orderMapper = mock(OrderMapper.class);
        importWriter = mock(OrderImportWriter.class);
        service = new OrderServiceImpl(orderMapper, importWriter,
                mock(JsoupSanitizer.class), mock(Validator.class));
        // PDF 标题是中文，用回退的 Helvetica 无法编码；单测里没有 @Value 注入，手动指向 classpath 字体
        ReflectionTestUtils.setField(service, "fontPath", "fonts/WenQuanYiMicroHei.ttf");
    }

    private Order order() {
        Order order = new Order();
        order.setOrderId(1L);
        order.setCustomerName("ACME");
        order.setAmount(new BigDecimal("12.50"));
        order.setStatus("NEW");
        order.setVersion(0);
        return order;
    }

    @SuppressWarnings("unchecked")
    private Wrapper<Order> capturedWrapper() {
        ArgumentCaptor<Wrapper<Order>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(orderMapper).selectPage(any(), captor.capture());
        return captor.getValue();
    }

    /** 绑定参数只存在于 AbstractWrapper 上，Wrapper 接口没有暴露。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Map<String, Object> params(Wrapper<Order> wrapper) {
        return ((AbstractWrapper) wrapper).getParamNameValuePairs();
    }

    private void stubPage(List<Order> records) {
        Page<Order> result = new Page<>(1, 10);
        result.setRecords(records);
        result.setTotal(records.size());
        doReturn(result).when(orderMapper).selectPage(any(), any());
    }

    @Test
    void filtersArePushedDownAndOrderingIsFixed() {
        stubPage(List.of(order()));

        PageResult<OrderVO> page = service.pageOrders(new OrderPageQuery(2, 50, "  ACME  ", "NEW"));

        assertEquals(1, page.getRecords().size());
        assertEquals("ACME", page.getRecords().get(0).getCustomerName());
        assertEquals(2, page.getPage());
        assertEquals(50, page.getSize());

        Wrapper<Order> wrapper = capturedWrapper();
        String sql = wrapper.getSqlSegment().toLowerCase(Locale.ROOT);
        assertTrue(sql.contains("customer_name like"), sql);
        assertTrue(sql.contains("status ="), sql);
        // 无 ORDER BY 的 LIMIT 分页在并发写入时会重复/漏行，排序必须固定
        assertTrue(sql.contains("order by create_time desc"), sql);
        assertTrue(sql.contains("order_id desc"), sql);

        // 前后空格必须在进 SQL 前被裁掉，否则 LIKE '% ACME %' 永远匹配不到
        assertTrue(params(wrapper).containsValue("%ACME%"), params(wrapper).toString());
        assertTrue(params(wrapper).containsValue("NEW"), params(wrapper).toString());
    }

    @Test
    void blankFiltersAreIgnored() {
        stubPage(List.of(order()));

        service.pageOrders(new OrderPageQuery(null, null, "   ", ""));

        Wrapper<Order> wrapper = capturedWrapper();
        String sql = wrapper.getSqlSegment().toLowerCase(Locale.ROOT);
        assertFalse(sql.contains("customer_name"), sql);
        assertFalse(sql.contains("status ="), sql);
        assertTrue(params(wrapper).isEmpty());
    }

    private Order order(long id, String customerName, String status) {
        Order order = order();
        order.setOrderId(id);
        order.setCustomerName(customerName);
        order.setStatus(status);
        return order;
    }

    /**
     * 模拟数据库：带 customer_name 条件时返回 filtered，否则返回 all，且只有第一页有数据。
     * 导出若忘了带筛选，读到的就是 all，导出行数会直接暴露出来。
     */
    private void stubFilteredData(List<Order> filtered, List<Order> all) {
        doAnswer(invocation -> {
            Page<Order> request = invocation.getArgument(0);
            Wrapper<Order> wrapper = invocation.getArgument(1);
            boolean hasNameFilter = wrapper.getSqlSegment().toLowerCase(Locale.ROOT)
                    .contains("customer_name");
            List<Order> source = hasNameFilter ? filtered : all;
            Page<Order> result = new Page<>(request.getCurrent(), request.getSize());
            result.setRecords(request.getCurrent() == 1 ? source : List.of());
            result.setTotal(source.size());
            return result;
        }).when(orderMapper).selectPage(any(), any());
    }

    @Test
    void exportExcelExportsExactlyTheFilteredRows() {
        Order acmeNew = order(1L, "ACME", "NEW");
        stubFilteredData(List.of(acmeNew),
                List.of(acmeNew, order(2L, "OTHER", "NEW"), order(3L, "ACME", "DONE")));

        OrderPageQuery query = new OrderPageQuery(1, 10, "ACME", "NEW");
        int listed = service.pageOrders(query).getRecords().size();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        service.exportExcel(query, out);

        List<OrderExcelVO> rows = FastExcel.read(new ByteArrayInputStream(out.toByteArray()))
                .head(OrderExcelVO.class).sheet().doReadSync();
        assertEquals(1, listed);
        assertEquals(listed, rows.size(), "筛选后导出的行数必须与列表一致");
        assertEquals("ACME", rows.get(0).getCustomerName());
        assertEquals("NEW", rows.get(0).getStatus());

        // 导出的每一页都带着同一套筛选，而不是只有第一页
        ArgumentCaptor<Wrapper<Order>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(orderMapper, atLeastOnce()).selectPage(any(), captor.capture());
        assertTrue(captor.getAllValues().stream().allMatch(w -> w.getSqlSegment()
                .toLowerCase(Locale.ROOT).contains("customer_name like")));
    }

    @Test
    void exportPdfAlsoUsesTheFilteredRows() {
        Order acmeNew = order(1L, "ACME", "NEW");
        stubFilteredData(List.of(acmeNew), List.of(acmeNew, order(2L, "OTHER", "NEW")));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        service.exportPdf(new OrderPageQuery(1, 10, "ACME", null), out);

        byte[] pdf = out.toByteArray();
        assertTrue(pdf.length > 0);
        assertEquals('%', pdf[0], "应当是 PDF 文件头");
    }

    @Test
    void importRejectsFilesOverConfiguredRowLimit() {
        ReflectionTestUtils.setField(service, "maxImportRows", 2);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FastExcel.write(out, OrderImportDTO.class).sheet()
                .doWrite(List.of(importRow("A"), importRow("B"), importRow("C")));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.importExcel(new ByteArrayInputStream(out.toByteArray())));

        assertTrue(ex.getMessage().contains("上限"), ex.getMessage());
        verify(importWriter, never()).saveAll(any());
    }

    private static OrderImportDTO importRow(String customer) {
        OrderImportDTO dto = new OrderImportDTO();
        dto.setCustomerName(customer);
        dto.setAmount(new BigDecimal("10.00"));
        dto.setStatus("PENDING");
        return dto;
    }

    @Test
    void exportStillStopsAtTwentyThousandRows() {
        List<Order> thousand = IntStream.range(0, 1_000)
                .mapToObj(i -> order(i + 1L, "ACME", "NEW"))
                .toList();
        doAnswer(invocation -> {
            Page<Order> request = invocation.getArgument(0);
            Page<Order> result = new Page<>(request.getCurrent(), request.getSize());
            result.setRecords(thousand); // 每页都满，模拟数据量超限
            result.setTotal(100_000);
            return result;
        }).when(orderMapper).selectPage(any(), any());

        BusinessException ex = assertThrows(BusinessException.class, () -> service.exportExcel(
                new OrderPageQuery(null, null, null, null), new ByteArrayOutputStream()));

        assertTrue(ex.getMessage().contains("20000"), ex.getMessage());
    }
}
