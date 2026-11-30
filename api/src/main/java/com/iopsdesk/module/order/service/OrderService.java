package com.iopsdesk.module.order.service;

import com.iopsdesk.common.PageResult;
import com.iopsdesk.module.order.dto.OrderCreateDTO;
import com.iopsdesk.module.order.dto.OrderPageQuery;
import com.iopsdesk.module.order.dto.OrderUpdateDTO;
import com.iopsdesk.module.order.vo.ImportResultVO;
import com.iopsdesk.module.order.vo.OrderStatsVO;
import com.iopsdesk.module.order.vo.OrderVO;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

public interface OrderService {

    PageResult<OrderVO> pageOrders(OrderPageQuery query);

    OrderVO getOrder(Long id);

    OrderVO createOrder(OrderCreateDTO dto);

    OrderVO updateOrder(Long id, OrderUpdateDTO dto);

    void deleteOrder(Long id);

    List<OrderStatsVO> stats(String status);

    /** 导出与列表共用同一套筛选条件，避免“筛完导出还是全量”。 */
    void exportExcel(OrderPageQuery query, OutputStream out);

    void exportPdf(OrderPageQuery query, OutputStream out);

    ImportResultVO importExcel(InputStream in);
}
