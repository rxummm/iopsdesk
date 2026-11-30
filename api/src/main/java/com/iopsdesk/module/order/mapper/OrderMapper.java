package com.iopsdesk.module.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iopsdesk.module.order.entity.Order;
import com.iopsdesk.module.order.vo.OrderStatsVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 单表 CRUD 直接用 BaseMapper；复杂聚合查询放到 XML，禁止为简单操作写同名 XML。
 */
public interface OrderMapper extends BaseMapper<Order> {

    /** 复杂多表/聚合查询放在 XML，分页交给 PaginationInnerInterceptor 改写 */
    List<OrderStatsVO> selectStats(@Param("status") String status);

    /**
     * 批量插入（Excel 导入用）：单条多值 INSERT，避免逐行往返。
     * 时间列由 SQL 的 NOW() 生成，保持「createTime/updateTime 不在 Service 手动 set」的约定。
     */
    int insertBatch(@Param("list") List<Order> orders);
}