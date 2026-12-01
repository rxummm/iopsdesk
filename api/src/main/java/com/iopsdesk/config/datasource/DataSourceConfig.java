package com.iopsdesk.config.datasource;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 控制面用固定 MySQL 库 iopsdeskdb；业务面按当前选中的 AS400 服务器路由。
 * 当前阶段 fake-mode=true：4 台“服务器”对应 4 个 MySQL 库；
 * 后续 fake-mode=false：同一套 routing key 改为 jdbc:as400:// 连接真实 IBM i。
 */
@Configuration
@RequiredArgsConstructor
public class DataSourceConfig {

    private final As400Servers servers;

    @Value("${app.mysql.url}") private String mysqlUrl;
    @Value("${app.mysql.username}") private String mysqlUsername;
    @Value("${app.mysql.password}") private String mysqlPassword;
    @Value("${app.mysql.params}") private String mysqlParams;
    @Value("${app.mysql.control-database}") private String controlDatabase;
    /** 控制库方言：mysql（默认，上线前继续用 MySQL）/ db2（路线 B，控制库迁 IoPSCTL） */
    @Value("${app.control.db-type:mysql}") private String controlDbType;
    @Value("${app.control.url-template:jdbc:as400://%s;libraries=IOPSCTL;naming=sql;date format=iso;time format=iso;translate binary=true;prompt=false}")
    private String controlUrlTemplate;
    @Value("${app.as400.host:localhost}") private String as400Host;
    @Value("${app.as400.url-template}") private String as400UrlTemplate;
    @Value("${app.as400.username}") private String as400Username;
    @Value("${app.as400.password}") private String as400Password;
    @Value("${DB_POOL_MAX_SIZE:10}") private int maxPoolSize;
    @Value("${DB_POOL_MIN_IDLE:1}") private int minIdle;

    private final Map<String, DataSource> businessDataSources = new LinkedHashMap<>();
    private final List<HikariDataSource> allPools = new ArrayList<>();

    @Bean(name = "controlDataSource")
    public DataSource controlDataSource() {
        boolean db2 = isControlDb2();
        String url = db2
                ? String.format(controlUrlTemplate, as400Host)
                : mysqlUrl + "/" + controlDatabase + mysqlParams;
        String username = db2 ? as400Username : mysqlUsername;
        String password = db2 ? as400Password : mysqlPassword;
        HikariDataSource pool = hikari("CONTROL-" + (db2 ? "DB2" : controlDatabase), url, username, password);
        allPools.add(pool);
        return pool;
    }

    private boolean isControlDb2() {
        return "db2".equalsIgnoreCase(controlDbType);
    }

    @Bean(name = "routingDataSource")
    @Primary
    public DataSource routingDataSource(@Qualifier("controlDataSource") DataSource controlDataSource) {
        // 只有本地模拟环境才建 MySQL 模拟库；真实模式（路线 A/B）绝不向控制库发 MySQL DDL。
        // 路线 B 控制库是 Db2，若不跳过这一步会直接启动失败。
        if (servers.isFakeMode() && !isControlDb2()) {
            FakeDatabaseInitializer.ensureDatabases(new JdbcTemplate(controlDataSource), servers);
        }
        for (String server : servers.getServers()) {
            String url;
            String username;
            String password;
            if (servers.isFakeMode()) {
                url = mysqlUrl + "/" + servers.databaseOf(server) + mysqlParams;
                username = mysqlUsername;
                password = mysqlPassword;
            } else {
                // N-01：模板里的 %s 必须是真实主机名，不是逻辑 LPAR 名。
                // 登录 Signon 也用 hostOf(server)，两处口径保持一致。
                url = String.format(as400UrlTemplate, servers.hostOf(server));
                username = as400Username;
                password = as400Password;
            }
            HikariDataSource pool = hikari("AS400-" + server, url, username, password);
            allPools.add(pool);
            businessDataSources.put(server, pool);
        }

        RoutingDataSource routing = new RoutingDataSource();
        routing.setTargetDataSources(new HashMap<>(businessDataSources));
        routing.setDefaultKey(servers.getDefaultServer());
        routing.setDefaultTargetDataSource(businessDataSources.get(servers.getDefaultServer()));
        routing.afterPropertiesSet();
        return routing;
    }

    @Bean(name = "businessDataSources")
    @DependsOn("routingDataSource")
    public Map<String, DataSource> businessDataSourcesBean() {
        return businessDataSources;
    }

    @Bean(name = "controlJdbcTemplate")
    public JdbcTemplate controlJdbcTemplate(@Qualifier("controlDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean(name = "businessJdbcTemplate")
    @Primary
    public JdbcTemplate businessJdbcTemplate(@Qualifier("routingDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @PreDestroy
    public void closePools() {
        for (HikariDataSource pool : allPools) {
            pool.close();
        }
    }

    private HikariDataSource hikari(String poolName, String url, String username, String password) {
        HikariConfig config = new HikariConfig();
        config.setPoolName(poolName);
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(maxPoolSize);
        config.setMinimumIdle(minIdle);
        config.setConnectionTimeout(30_000);
        config.setIdleTimeout(600_000);
        config.setMaxLifetime(1_800_000);
        // 4 台 LPAR 各自建池。默认值 1 会在构造时强制建连，任何一台 LPAR 临时不可达
        // 都会让整个应用起不来；改成 -1 让连接在首次使用时建立，单台故障只影响该台请求。
        // 健康检查仍会通过 DataSourceHealthIndicator 反映真实状态。
        config.setInitializationFailTimeout(-1);
        return new HikariDataSource(config);
    }
}