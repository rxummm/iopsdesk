package com.iopsdesk.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * SQL 方言开关（上线替换包的一部分）。
 *
 * <p>本地/演示用 MySQL；真实 AS400 用 Db2 for i。分页方言已由
 * {@link MybatisPlusConfig} 按同一开关自动选择；这里负责 **手写 SQL**
 * （JdbcTemplate / MyBatis-Plus `.last()`）的方言差异，避免上线时再改 Java 源码。
 */
@Component
public class SqlDialect {

    private final boolean mysql;

    public SqlDialect(@Value("${app.fake-mode:true}") boolean fakeMode) {
        this.mysql = fakeMode;
    }

    public boolean isMysql() {
        return mysql;
    }

    /** 行数限制：MySQL 用 LIMIT，Db2 for i 用 FETCH FIRST n ROWS ONLY。 */
    public String limit(int rows) {
        return mysql ? "LIMIT " + rows : "FETCH FIRST " + rows + " ROWS ONLY";
    }
}
