package com.iopsdesk.module.order.service.impl;

import cn.idev.excel.FastExcel;
import cn.idev.excel.context.AnalysisContext;
import cn.idev.excel.event.AnalysisEventListener;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.module.order.dto.OrderCreateDTO;
import com.iopsdesk.module.order.dto.OrderImportDTO;
import com.iopsdesk.module.order.dto.OrderPageQuery;
import com.iopsdesk.module.order.dto.OrderUpdateDTO;
import com.iopsdesk.module.order.entity.Order;
import com.iopsdesk.module.order.mapper.OrderMapper;
import com.iopsdesk.module.order.service.OrderService;
import com.iopsdesk.module.order.vo.ImportErrorVO;
import com.iopsdesk.module.order.vo.ImportResultVO;
import com.iopsdesk.module.order.vo.OrderExcelVO;
import com.iopsdesk.module.order.vo.OrderStatsVO;
import com.iopsdesk.module.order.vo.OrderVO;
import com.iopsdesk.util.JsoupSanitizer;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    /** 导出单页读取行数；上限防止一次导出把 heap 与数据库拖垮。 */
    private static final int EXPORT_PAGE_SIZE = 1_000;
    private static final int EXPORT_MAX_ROWS = 20_000;

    private final OrderMapper orderMapper;
    private final OrderImportWriter orderImportWriter;
    private final JsoupSanitizer jsoupSanitizer;
    private final Validator validator;

    @Value("${app.pdf.font:fonts/WenQuanYiMicroHei.ttf}")
    private String fontPath;

    /** 单次导入行数上限：解析阶段全量读入内存，不设上限等于把 OOM 交给用户上传的文件决定。 */
    @Value("${app.order.import.max-rows:5000}")
    private int maxImportRows = 5000;

    @Override
    public PageResult<OrderVO> pageOrders(OrderPageQuery query) {
        Page<Order> page = new Page<>(query.pageValue(), query.sizeValue());
        IPage<Order> result = orderMapper.selectPage(page, filterWrapper(query));
        List<OrderVO> list = result.getRecords().stream().map(this::toVO).toList();
        return new PageResult<>(list, result.getTotal(), query.pageValue(), query.sizeValue());
    }

    /**
     * 列表与导出共用的筛选条件。
     * 两边各写一份时很容易只改了列表、导出仍读全表，用户看到的就是“筛选后导出变成全量”。
     */
    private LambdaQueryWrapper<Order> filterWrapper(OrderPageQuery query) {
        String customerName = TextNormalizer.trimToNull(query.customerName());
        String status = TextNormalizer.trimToNull(query.status());
        return new LambdaQueryWrapper<Order>()
                .like(customerName != null, Order::getCustomerName, customerName)
                .eq(status != null, Order::getStatus, status)
                // 固定排序：无 ORDER BY 的 LIMIT 分页在并发写入时可能重复/漏行
                .orderByDesc(Order::getCreateTime)
                .orderByDesc(Order::getOrderId);
    }

    @Override
    public OrderVO getOrder(Long id) {
        Order order = orderMapper.selectById(id);
        if (order == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND);
        }
        return toVO(order);
    }

    @Override
    public OrderVO createOrder(OrderCreateDTO dto) {
        Order order = new Order();
        order.setCustomerName(dto.getCustomerName());
        order.setAmount(dto.getAmount());
        order.setStatus(dto.getStatus());
        order.setRemarkHtml(jsoupSanitizer.sanitize(dto.getRemarkHtml()));
        // createTime / updateTime 由 MetaObjectHandler 自动填充，Service 禁止手动 set
        orderMapper.insert(order);
        return toVO(orderMapper.selectById(order.getOrderId()));
    }

    @Override
    public OrderVO updateOrder(Long id, OrderUpdateDTO dto) {
        if (orderMapper.selectById(id) == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND);
        }
        Order order = new Order();
        order.setOrderId(id);
        order.setCustomerName(dto.getCustomerName());
        order.setAmount(dto.getAmount());
        order.setStatus(dto.getStatus());
        order.setRemarkHtml(jsoupSanitizer.sanitize(dto.getRemarkHtml()));
        // @NotNull 校验保证 version 有值；OptimisticLockerInnerInterceptor 自动处理版本条件
        order.setVersion(dto.getVersion());

        int rows = orderMapper.updateById(order);
        if (rows == 0) {
            throw new BusinessException(ErrorCode.ORDER_VERSION_CONFLICT);
        }
        return toVO(orderMapper.selectById(id));
    }

    @Override
    public void deleteOrder(Long id) {
        if (orderMapper.selectById(id) == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND);
        }
        orderMapper.deleteById(id);
    }

    @Override
    public List<OrderStatsVO> stats(String status) {
        return orderMapper.selectStats(status);
    }

    @Override
    public void exportExcel(OrderPageQuery query, OutputStream out) {
        List<Order> orders = loadOrdersForExport(query);
        List<OrderExcelVO> rows = orders.stream()
                .map(o -> new OrderExcelVO(o.getOrderId(), o.getCustomerName(), o.getAmount(),
                        o.getStatus(), o.getRemarkHtml(), o.getVersion(), o.getCreateTime()))
                .toList();
        FastExcel.write(out, OrderExcelVO.class).sheet("订单").doWrite(rows);
    }

    /**
     * PDF 中文字体从 classpath 读取（ClassPathResource），不依赖 IBM i 系统字体探测。
     * PDFBox 3 使用 PDType0Font.load(document, InputStream)。
     */
    @Override
    public void exportPdf(OrderPageQuery query, OutputStream out) {
        try (PDDocument document = new PDDocument()) {
            PDFont font = loadFont(document);
            List<Order> orders = loadOrdersForExport(query);
            int perPage = 25;
            int total = Math.max(orders.size(), 1);
            for (int start = 0; start < total; start += perPage) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    float y = 800f;
                    content.beginText();
                    content.setFont(font, 16f);
                    content.newLineAtOffset(50f, y);
                    content.showText("订单列表");
                    content.endText();
                    y -= 36f;
                    int end = Math.min(start + perPage, orders.size());
                    for (int i = start; i < end; i++) {
                        Order o = orders.get(i);
                        content.beginText();
                        content.setFont(font, 10f);
                        content.newLineAtOffset(50f, y);
                        content.showText(String.format(Locale.ROOT, "%d | %s | %s | %s",
                                o.getOrderId(), o.getCustomerName(), o.getAmount(), o.getStatus()));
                        content.endText();
                        y -= 26f;
                    }
                }
            }
            document.save(out);
        } catch (IOException e) {
            log.error("PDF 生成失败: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "PDF 生成失败");
        }
    }

    private PDFont loadFont(PDDocument document) {
        try (InputStream in = new ClassPathResource(fontPath).getInputStream()) {
            return PDType0Font.load(document, in);
        } catch (Exception e) {
            log.error("PDF 中文字体加载失败 path={}，中文可能乱码：{}", fontPath, e.getMessage());
            return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        }
    }

    /**
     * 解析/校验在事务外完成，只有最终 INSERT 在 {@link OrderImportWriter} 的短事务内，
     * 避免大文件解析期间长时间占用数据库连接与行锁。
     */
    @Override
    public ImportResultVO importExcel(InputStream in) {
        List<RowData> rows = new ArrayList<>();
        try {
            FastExcel.read(in, OrderImportDTO.class, new AnalysisEventListener<OrderImportDTO>() {
                @Override
                public void invoke(OrderImportDTO data, AnalysisContext context) {
                    int row = context.readRowHolder().getRowIndex() + 1;
                    // 提前失败：FastExcel 会把整份文件读进内存，行数不设上限等于把 OOM 交给文件决定，
                    // 而且超限后继续校验没有意义（反正整批不会写）
                    if (rows.size() >= maxImportRows) {
                        throw new BusinessException(ErrorCode.BAD_REQUEST,
                                "导入行数超过上限 " + maxImportRows + " 行，请拆分文件后重试");
                    }
                    rows.add(new RowData(row, data, validateRow(data)));
                }

                @Override
                public void doAfterAllAnalysed(AnalysisContext context) {
                    // no-op
                }
            }).sheet().doRead();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Excel 解析失败: {}", e.getMessage());
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Excel 解析失败，请检查文件格式");
        }

        List<ImportErrorVO> errors = rows.stream()
                .filter(r -> r.error() != null)
                .map(r -> new ImportErrorVO(r.row(), r.error()))
                .toList();

        if (!errors.isEmpty()) {
            ImportResultVO result = new ImportResultVO(rows.size(), 0, errors);
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "导入失败：" + errors.size() + " 行数据不合法，已整批回滚", result);
        }

        List<Order> orders = new ArrayList<>(rows.size());
        LocalDateTime now = LocalDateTime.now();
        for (RowData rowData : rows) {
            Order order = new Order();
            order.setCustomerName(rowData.data().getCustomerName());
            order.setAmount(rowData.data().getAmount());
            order.setStatus(rowData.data().getStatus());
            order.setRemarkHtml(jsoupSanitizer.sanitize(rowData.data().getRemarkHtml()));
            order.setCreateTime(now);
            order.setUpdateTime(now);
            orders.add(order);
        }
        orderImportWriter.saveAll(orders);
        return new ImportResultVO(rows.size(), rows.size(), List.of());
    }

    /**
     * 分页读取导出数据，超过上限直接拒绝，避免全表加载。
     * 筛选条件与列表一致，排序也一致（同一次筛选，列表和导出的行序应相同）。
     */
    private List<Order> loadOrdersForExport(OrderPageQuery query) {
        List<Order> all = new ArrayList<>();
        for (int pageNo = 1; ; pageNo++) {
            Page<Order> page = new Page<>(pageNo, EXPORT_PAGE_SIZE, false);
            List<Order> batch = orderMapper.selectPage(page, filterWrapper(query)).getRecords();
            if (batch.isEmpty()) {
                break;
            }
            all.addAll(batch);
            if (all.size() > EXPORT_MAX_ROWS) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "导出数据超过 " + EXPORT_MAX_ROWS + " 行，请缩小筛选范围");
            }
        }
        return all;
    }

    private String validateRow(OrderImportDTO dto) {
        if (dto == null) {
            return "空行";
        }
        Set<ConstraintViolation<OrderImportDTO>> violations = validator.validate(dto);
        if (violations.isEmpty()) {
            return null;
        }
        return violations.stream()
                .map(v -> v.getPropertyPath().toString() + ":" + v.getMessage())
                .reduce((a, b) -> a + "；" + b)
                .orElse("未知错误");
    }

    private OrderVO toVO(Order order) {
        if (order == null) {
            return null;
        }
        OrderVO vo = new OrderVO();
        vo.setOrderId(order.getOrderId());
        vo.setCustomerName(order.getCustomerName());
        vo.setAmount(order.getAmount());
        vo.setStatus(order.getStatus());
        vo.setRemarkHtml(order.getRemarkHtml());
        vo.setVersion(order.getVersion());
        vo.setCreateTime(order.getCreateTime());
        vo.setUpdateTime(order.getUpdateTime());
        return vo;
    }

    private record RowData(int row, OrderImportDTO data, String error) {
    }
}