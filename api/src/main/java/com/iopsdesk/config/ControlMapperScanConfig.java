package com.iopsdesk.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 控制面（固定 iopsdeskdb）只保留「跨 LPAR 必须集中」的表：
 *  - audit：审计要能回答“谁切到了哪台”，必须全局一份
 *  - auth：LOGIN_ATTEMPT 全局一份，否则锁定阈值等于被 4 台 LPAR 放大 4 倍
 * 菜单 / 权限 / 审批 / 用户组 / 通知随业务路由下沉，见 BusinessMapperScanConfig。
 */
@Configuration
@MapperScan(
        basePackages = {
                "com.iopsdesk.module.auth.mapper",
                "com.iopsdesk.module.audit.mapper"
        },
        sqlSessionFactoryRef = "controlSqlSessionFactory"
)
public class ControlMapperScanConfig {
}