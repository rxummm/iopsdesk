package com.iopsdesk.module.order.service.impl;

import com.iopsdesk.module.order.entity.Order;
import com.iopsdesk.module.order.mapper.OrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Excel 导入的写入端：只负责事务内的批量 INSERT。
 * 解析/校验在事务外完成，避免大文件解析期间长时间占用数据库连接与行锁。
 */
@Service
@RequiredArgsConstructor
public class OrderImportWriter {

    /** 单批多值 INSERT 行数：兼顾吞吐与 max_allowed_packet。 */
    private static final int BATCH_SIZE = 500;

    private final OrderMapper orderMapper;

    @Transactional(rollbackFor = Exception.class)
    public void saveAll(List<Order> orders) {
        for (int i = 0; i < orders.size(); i += BATCH_SIZE) {
            orderMapper.insertBatch(orders.subList(i, Math.min(i + BATCH_SIZE, orders.size())));
        }
    }
}
