package com.iopsdesk.module.order.controller;

import com.iopsdesk.common.ApiResponse;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.audit.annotation.AuditLog;
import com.iopsdesk.module.order.dto.OrderCreateDTO;
import com.iopsdesk.module.order.dto.OrderPageQuery;
import com.iopsdesk.module.order.dto.OrderUpdateDTO;
import com.iopsdesk.module.order.service.OrderService;
import com.iopsdesk.module.order.vo.ImportResultVO;
import com.iopsdesk.module.order.vo.OrderStatsVO;
import com.iopsdesk.module.order.vo.OrderVO;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
@Validated
public class OrderController {

    private final OrderService orderService;

    @GetMapping
    @PreAuthorize("@access.canUse('ORDER')")
    public ApiResponse<PageResult<OrderVO>> page(@Valid OrderPageQuery query) {
        return ApiResponse.ok(orderService.pageOrders(query));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@access.canUse('ORDER')")
    public ApiResponse<OrderVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(orderService.getOrder(id));
    }

    @PostMapping
    @PreAuthorize("@access.canUse('ORDER')")
    public ApiResponse<OrderVO> create(@Valid @RequestBody OrderCreateDTO dto) {
        return ApiResponse.ok(orderService.createOrder(dto));
    }

    @PutMapping("/{id}")
    @PreAuthorize("@access.canUse('ORDER')")
    public ApiResponse<OrderVO> update(@PathVariable Long id, @Valid @RequestBody OrderUpdateDTO dto) {
        return ApiResponse.ok(orderService.updateOrder(id, dto));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@access.canUse('ORDER')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        orderService.deleteOrder(id);
        return ApiResponse.ok();
    }

    @GetMapping("/stats")
    @PreAuthorize("@access.canUse('ORDER')")
    public ApiResponse<List<OrderStatsVO>> stats(@RequestParam(required = false) String status) {
        return ApiResponse.ok(orderService.stats(status));
    }

    /**
     * 导出接受与列表相同的筛选参数（customerName / status）。
     * page / size 对导出无意义，由 {@link OrderPageQuery} 携带但不会被读取。
     */
    @GetMapping("/export/excel")
    @PreAuthorize("@access.canUse('ORDER')")
    @AuditLog(action = "EXPORT_EXCEL", target = "ORDER")
    public void exportExcel(@Valid OrderPageQuery query, HttpServletResponse response) throws IOException {
        // 先完整生成再写响应头：生成失败时还能返回 JSON 错误，而不是半个 xlsx
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        orderService.exportExcel(query, buffer);
        byte[] bytes = buffer.toByteArray();
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Content-Disposition", "attachment; filename=orders.xlsx");
        response.setContentLength(bytes.length);
        response.getOutputStream().write(bytes);
    }

    @GetMapping("/export/pdf")
    @PreAuthorize("@access.canUse('ORDER')")
    @AuditLog(action = "EXPORT_PDF", target = "ORDER")
    public void exportPdf(@Valid OrderPageQuery query, HttpServletResponse response) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        orderService.exportPdf(query, buffer);
        byte[] bytes = buffer.toByteArray();
        response.setContentType("application/pdf");
        response.setHeader("Content-Disposition", "attachment; filename=orders.pdf");
        response.setContentLength(bytes.length);
        response.getOutputStream().write(bytes);
    }

    @PostMapping(value = "/import/excel", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@access.canUse('ORDER')")
    @AuditLog(action = "IMPORT_EXCEL", target = "ORDER")
    public ApiResponse<ImportResultVO> importExcel(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "上传文件不能为空");
        }
        try (InputStream in = file.getInputStream()) {
            return ApiResponse.ok(orderService.importExcel(in));
        }
    }
}
