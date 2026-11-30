package com.iopsdesk.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 业务面：按 AS400_SERVER 路由到当前 LPAR 的库。
 * 每台 LPAR 各放一套完整的菜单 / 权限 / 审批 / 通知数据，切换 LPAR 即整套换血。
 */
@Configuration
@MapperScan(
        basePackages = {
                "com.iopsdesk.module.order.mapper",
                "com.iopsdesk.module.inventory.mapper",
                "com.iopsdesk.module.monitor.mapper",
                "com.iopsdesk.module.menu.mapper",
                "com.iopsdesk.module.access.mapper",
                "com.iopsdesk.module.notification.mapper"
        },
        sqlSessionFactoryRef = "businessSqlSessionFactory"
)
public class BusinessMapperScanConfig {
}