package com.iopsdesk.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.iopsdesk.common.PageLimits;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 两套分页拦截器（路线 B 准备，2026-11-30）。
 *
 * <p>此前控制面与业务面共用同一个拦截器，DbType 只按 fake-mode 二选一：
 * 路线 A 生产（fake-mode=false、控制库仍是 MySQL）会把 DB2 分页 SQL 打到 MySQL，
 * 导致通知/审计等控制面分页查询失败。现在控制面按 {@code app.control.db-type} 选择，
 * 业务面按 fake-mode 选择，互不干扰。
 */
@Configuration
public class MybatisPlusConfig {

    @Value("${app.fake-mode:true}")
    private boolean fakeMode;

    @Value("${app.control.db-type:mysql}")
    private String controlDbType;

    /** 控制面分页方言：路线 A=MySQL，路线 B=DB2 */
    @Bean("controlMybatisPlusInterceptor")
    public MybatisPlusInterceptor controlMybatisPlusInterceptor() {
        return interceptor("db2".equalsIgnoreCase(controlDbType) ? DbType.DB2 : DbType.MYSQL);
    }

    /** 业务面分页方言：本地模拟=MySQL，真实 AS400=DB2 */
    @Bean("businessMybatisPlusInterceptor")
    public MybatisPlusInterceptor businessMybatisPlusInterceptor() {
        return interceptor(fakeMode ? DbType.MYSQL : DbType.DB2);
    }

    private MybatisPlusInterceptor interceptor(DbType dbType) {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(dbType);
        pagination.setMaxLimit((long) PageLimits.MAX_PAGE_SIZE);
        pagination.setOverflow(false);
        interceptor.addInnerInterceptor(pagination);
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        interceptor.addInnerInterceptor(new BlockAttackInnerInterceptor());
        return interceptor;
    }
}
