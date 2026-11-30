package com.iopsdesk.config;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import javax.sql.DataSource;

/**
 * 两套 SqlSessionFactory：
 *  1) controlSqlSessionFactory -> iopsdeskdb 控制面表（菜单/超管/错误码/审计/登录尝试）
 *  2) businessSqlSessionFactory -> 按 AS400_SERVER 路由的业务库（订单/库存/监控）
 * 这样切换服务器只影响业务数据，不影响权限与控制面。
 */
@Configuration
public class MybatisFactoryConfig {

    /**
     * XML mapper 位置可通过环境变量替换：本地默认 MySQL 版，生产 ibmi profile 默认
     * AS400 版；也可设为 file:/home/iopsdesk/config/mapper-as400/*.xml 指向外部文件，
     * 实现"上线后只替换 mapper 文件、不改 jar"。
     */
    @Value("${app.mybatis.mapper-locations:classpath*:mapper/**/*.xml}")
    private String mapperLocations;

    @Bean("controlSqlSessionFactory")
    public SqlSessionFactory controlSqlSessionFactory(
            @Qualifier("controlDataSource") DataSource dataSource,
            AuditMetaObjectHandler metaObjectHandler,
            @Qualifier("controlMybatisPlusInterceptor") MybatisPlusInterceptor interceptor) throws Exception {
        // 控制面也需要分页（通知列表等），否则 selectPage 不生效、total 恒为 0。
        // 控制面没有 XML mapper，不加载 mapperLocations。
        return buildFactory(dataSource, metaObjectHandler, interceptor, false);
    }

    @Bean("businessSqlSessionFactory")
    @org.springframework.context.annotation.Primary
    public SqlSessionFactory businessSqlSessionFactory(
            @Qualifier("routingDataSource") DataSource dataSource,
            AuditMetaObjectHandler metaObjectHandler,
            @Qualifier("businessMybatisPlusInterceptor") MybatisPlusInterceptor interceptor) throws Exception {
        return buildFactory(dataSource, metaObjectHandler, interceptor, true);
    }

    /** 两套工厂的差异只有数据源与是否加载 XML mapper，其余配置保持一致。 */
    private SqlSessionFactory buildFactory(DataSource dataSource,
                                           AuditMetaObjectHandler metaObjectHandler,
                                           MybatisPlusInterceptor interceptor,
                                           boolean loadMapperXml) throws Exception {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setGlobalConfig(globalConfig(metaObjectHandler));
        MybatisConfiguration configuration = newConfiguration();
        configuration.addInterceptor(interceptor);
        factory.setConfiguration(configuration);
        if (loadMapperXml) {
            Resource[] mappers = new PathMatchingResourcePatternResolver()
                    .getResources(mapperLocations);
            factory.setMapperLocations(mappers);
        }
        return factory.getObject();
    }

    private MybatisConfiguration newConfiguration() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setDefaultStatementTimeout(30);
        return configuration;
    }

    private GlobalConfig globalConfig(AuditMetaObjectHandler metaObjectHandler) {
        GlobalConfig config = new GlobalConfig();
        config.setMetaObjectHandler(metaObjectHandler);
        GlobalConfig.DbConfig dbConfig = new GlobalConfig.DbConfig();
        dbConfig.setIdType(com.baomidou.mybatisplus.annotation.IdType.AUTO);
        config.setDbConfig(dbConfig);
        return config;
    }
}