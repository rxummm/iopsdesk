package com.iopsdesk.config;

import com.iopsdesk.config.datasource.As400Servers;
import jakarta.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 自建迁移（不用 Flyway/Liquibase）：
 *  1) C*.sql 是「每个库都要有」的表：控制库跑一次，4 台 LPAR 各跑一次；
 *  2) B*.sql 只在业务面（4 台 AS400，当前是 4 个 MySQL 库）执行；
 *  3) 每个库各自用 SCHEMA_VERSION 去重，重复启动不会重复迁移。
 * 已执行脚本不可修改，变更只能新增版本文件。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DatabaseMigrationRunner implements ApplicationRunner {

    private final JdbcTemplate controlJdbcTemplate;
    private final Map<String, DataSource> businessDataSources;
    private final As400Servers servers;

    @Value("${app.migration.enabled:true}")
    private boolean enabled;

    /** 多实例同时启动时争抢迁移锁的等待秒数（N-12） */
    @Value("${app.migration.lock-seconds:60}")
    private int lockSeconds;

    private static final String MIGRATION_LOCK = "iopsdesk_schema_migration";

    public DatabaseMigrationRunner(@Qualifier("controlJdbcTemplate") JdbcTemplate controlJdbcTemplate,
                                   @Qualifier("businessDataSources") Map<String, DataSource> businessDataSources,
                                   As400Servers servers) {
        this.controlJdbcTemplate = controlJdbcTemplate;
        this.businessDataSources = businessDataSources;
        this.servers = servers;
    }

    @Override
    public void run(@Nullable ApplicationArguments args) throws Exception {
        if (!enabled) {
            log.info("数据库迁移已关闭 (app.migration.enabled=false)");
            return;
        }
        // N-12：控制库是固定 MySQL，用 GET_LOCK 做跨实例互斥。
        // 锁必须绑定在同一条 JDBC 连接上，因此整段迁移期间独占该连接。
        DataSource controlDs = controlJdbcTemplate.getDataSource();
        Connection lockConnection = DataSourceUtils.getConnection(controlDs);
        try {
            if (!acquireLock(lockConnection)) {
                throw new IllegalStateException("获取数据库迁移锁超时：另一个实例正在执行迁移，"
                        + "请等待其完成后再启动（或手工释放 " + MIGRATION_LOCK + " 锁）");
            }
            doMigrate();
        } finally {
            releaseLock(lockConnection);
            DataSourceUtils.releaseConnection(lockConnection, controlDs);
        }
    }

    private boolean acquireLock(Connection connection) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
            ps.setString(1, MIGRATION_LOCK);
            ps.setInt(2, Math.max(1, lockSeconds));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) == 1;
            }
        }
    }

    private void releaseLock(Connection connection) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            ps.setString(1, MIGRATION_LOCK);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
            }
        } catch (SQLException e) {
            log.warn("释放数据库迁移锁失败: {}", e.getMessage());
        }
    }

    private void doMigrate() throws Exception {
        // 控制库必须成功；业务库分级：默认 LPAR 失败即启动失败，其余 LPAR 只告警。
        // 否则一台 AS400 不可达就会让 4 台机器上的系统整体起不来。
        applyScripts(controlJdbcTemplate, "classpath*:db/migration/common/*.sql");

        List<String> failedServers = new ArrayList<>();
        for (Map.Entry<String, DataSource> entry : businessDataSources.entrySet()) {
            String server = entry.getKey();
            boolean strict = server.equalsIgnoreCase(servers.getDefaultServer());
            try {
                JdbcTemplate businessJdbc = new JdbcTemplate(entry.getValue());
                // 每台 LPAR 各放一套完整的菜单 / 权限 / 审批 / 用户目录，所以 common 脚本要在每台都跑一遍。
                // 各库各自用 SCHEMA_VERSION 去重；默认库与控制库同库（iopsdeskdb），第二次会整段跳过。
                applyScripts(businessJdbc, "classpath*:db/migration/common/*.sql");
                applyScripts(businessJdbc, "classpath*:db/migration/business/*.sql");
                log.info("业务库 {} 迁移完成", server);
            } catch (Exception e) {
                if (strict) {
                    throw e;
                }
                failedServers.add(server);
                log.error("业务库 {} 迁移失败，跳过并继续启动（非默认 LPAR，需人工跟进）：{}",
                        server, e.getMessage(), e);
            }
        }
        if (!failedServers.isEmpty()) {
            log.error("本次启动有 {} 个 LPAR 迁移未完成：{}。这些 LPAR 的结构可能落后于代码，处理前不要再切流过去。",
                    failedServers.size(), failedServers);
        }
    }

    private void applyScripts(JdbcTemplate jdbcTemplate, String pattern) throws Exception {
        ensureSchemaVersionTable(jdbcTemplate);
        List<String> applied = jdbcTemplate.queryForList("SELECT VERSION FROM SCHEMA_VERSION", String.class);

        ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources(pattern);
        // 必须按“字母前缀 + 数字”排序，不能按文件名字符串排：
        // 字符串序会把 C10/C11/C12 排到 C1 前面，导致新库上“先改表、后建表”直接失败。
        Arrays.sort(resources, Comparator.comparing(resource -> versionOrder(resource.getFilename())));

        for (Resource resource : resources) {
            String filename = resource.getFilename();
            if (filename == null) {
                continue;
            }
            String version = filename.contains("__")
                    ? filename.substring(0, filename.indexOf("__"))
                    : filename.replace(".sql", "");
            String script;
            try (InputStream in = resource.getInputStream()) {
                script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            String checksum = checksum(script);
            if (applied.contains(version)) {
                // 已执行脚本不可修改：内容一旦变化就拒绝启动，避免"库里是旧结构、代码是新逻辑"的静默漂移。
                verifyChecksum(jdbcTemplate, version, filename, checksum);
                log.info("迁移 {} 已执行，跳过 ({})", version, filename);
                continue;
            }
            List<String> statements = splitStatements(script);
            // 每个脚本包一层事务：失败即停、版本标记只在全部语句成功后写入。
            // 注意 MySQL DDL 会隐式提交，因此这里不承诺 DDL 原子回滚，只保证「失败定位 + 不误标版本」。
            TransactionTemplate tx = new TransactionTemplate(
                    new DataSourceTransactionManager(jdbcTemplate.getDataSource()));
            tx.executeWithoutResult(status -> {
                int index = 0;
                for (String statement : statements) {
                    index++;
                    try {
                        jdbcTemplate.execute(statement);
                    } catch (Exception e) {
                        String preview = statement.length() > 160 ? statement.substring(0, 160) + "..." : statement;
                        throw new IllegalStateException("迁移 " + version + " (" + filename + ") 第 "
                                + index + " 条语句执行失败: " + preview, e);
                    }
                }
                jdbcTemplate.update("INSERT INTO SCHEMA_VERSION (VERSION, DESCRIPTION) VALUES (?, ?)",
                        version, filename);
                jdbcTemplate.update("INSERT INTO SCHEMA_CHECKSUM (VERSION, CHECKSUM) VALUES (?, ?)",
                        version, checksum);
            });
            log.info("迁移 {} 执行成功 ({})，共 {} 条语句", version, filename, statements.size());
        }
    }

    /** 生成可排序的键：字母前缀 + 补零数字，保证 C1 < C2 < ... < C10 < C11。 */
    private String versionOrder(String filename) {
        if (filename == null) {
            return "";
        }
        String base = filename.contains("__")
                ? filename.substring(0, filename.indexOf("__"))
                : filename.replace(".sql", "");
        int i = 0;
        while (i < base.length() && !Character.isDigit(base.charAt(i))) {
            i++;
        }
        int j = i;
        while (j < base.length() && Character.isDigit(base.charAt(j))) {
            j++;
        }
        String prefix = base.substring(0, i).toUpperCase(Locale.ROOT);
        String digits = base.substring(i, j);
        long number = digits.isEmpty() ? 0L : Long.parseLong(digits);
        return prefix + String.format("%06d", number) + "|" + filename;
    }

    /**
     * 已执行脚本的 checksum 比对：
     *  - 老版本没有基线（升级前就执行过）→ 首次运行时以当前内容为基线，不阻断启动；
     *  - 已有基线且不一致 → 抛异常停止启动（这是唯一能发现"脚本被改过"的时机）。
     */
    private void verifyChecksum(JdbcTemplate jdbcTemplate, String version, String filename, String checksum) {
        List<String> stored = jdbcTemplate.queryForList(
                "SELECT CHECKSUM FROM SCHEMA_CHECKSUM WHERE VERSION = ?", String.class, version);
        if (stored.isEmpty()) {
            jdbcTemplate.update("INSERT INTO SCHEMA_CHECKSUM (VERSION, CHECKSUM) VALUES (?, ?)",
                    version, checksum);
            log.info("迁移 {} 的 checksum 基线已建立", version);
            return;
        }
        if (!checksum.equals(stored.get(0))) {
            throw new IllegalStateException("迁移脚本 " + filename + " 内容已变更（checksum 与首次执行时不一致）。"
                    + "已执行脚本不可修改，请新增版本文件；确需重建基线请手工更新 SCHEMA_CHECKSUM。");
        }
    }

    /** 规范化后取 SHA-256：统一换行符、去 BOM 与尾部空白，避免 CRLF/LF 差异造成误报。 */
    private String checksum(String script) {
        String normalized = script.replace("\r\n", "\n").replace('\r', '\n')
                .replace("\uFEFF", "").stripTrailing();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }

    private void ensureSchemaVersionTable(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS SCHEMA_VERSION ("
                + " ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + " VERSION VARCHAR(64) NOT NULL UNIQUE,"
                + " DESCRIPTION VARCHAR(255),"
                + " APPLIED_AT DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        // 单独一张表存 checksum：不改动既有 SCHEMA_VERSION 结构，也不需要 INFORMATION_SCHEMA 探测列。
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS SCHEMA_CHECKSUM ("
                + " VERSION VARCHAR(64) NOT NULL PRIMARY KEY,"
                + " CHECKSUM VARCHAR(64) NOT NULL,"
                + " UPDATED_AT DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
    }

    /**
     * 按分号切分，但忽略 -- 注释与单引号字符串内的分号。
     * 项目规则：COMMENT / 字符串字面量中禁止写分号，否则直接报错，避免静默切错语句。
     * 另识别 BEGIN...END 复合块（触发器/存储过程）：块内分号不切分。
     * 判定方式：块深度 = BEGIN 计数 - END 计数，"END IF/LOOP/WHILE/CASE/REPEAT" 属于块内语句结束符，不计入。
     * 注意：裸 "BEGIN;"（MySQL 事务开始）会被当成块起始，项目脚本请用 START TRANSACTION / 由 TransactionTemplate 管理事务。
     */
    private List<String> splitStatements(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        StringBuilder word = new StringBuilder();
        boolean inQuote = false;
        boolean lineComment = false;
        BlockState block = new BlockState();

        for (int i = 0; i < script.length(); i++) {
            char c = script.charAt(i);
            if (lineComment) {
                if (c == '\n' || c == '\r') {
                    lineComment = false;
                    current.append('\n');
                }
                continue;
            }
            if (inQuote) {
                if (c == ';') {
                    throw new IllegalArgumentException("字符串/COMMENT 中禁止使用分号，请改写脚本");
                }
                current.append(c);
                if (c == '\'') {
                    if (i + 1 < script.length() && script.charAt(i + 1) == '\'') {
                        current.append(script.charAt(++i)); // SQL 转义的 ''
                    } else {
                        inQuote = false;
                    }
                }
                continue;
            }
            if (c == '-' && i + 1 < script.length() && script.charAt(i + 1) == '-') {
                block.onWord(flushWord(word));
                lineComment = true;
                i++;
                continue;
            }
            if (c == '\'') {
                block.onWord(flushWord(word));
                inQuote = true;
                current.append(c);
                continue;
            }
            if (Character.isLetterOrDigit(c) || c == '_') {
                word.append(c);
                current.append(c);
                continue;
            }
            block.onWord(flushWord(word));
            if (c == ';') {
                block.onSemicolon();
                if (block.depth > 0) {
                    // 复合块（BEGIN...END）内部的分号是语句分隔，不是脚本分隔
                    current.append(c);
                    continue;
                }
                String statement = current.toString().trim();
                if (!statement.isEmpty()) {
                    statements.add(statement);
                }
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        block.onWord(flushWord(word));
        if (inQuote) {
            throw new IllegalArgumentException("脚本存在未闭合的单引号");
        }
        if (block.depth != 0) {
            throw new IllegalArgumentException("脚本存在未闭合的 BEGIN/END 块");
        }
        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            statements.add(tail);
        }
        return statements;
    }

    private String flushWord(StringBuilder word) {
        if (word.length() == 0) {
            return "";
        }
        String keyword = word.toString().toUpperCase(Locale.ROOT);
        word.setLength(0);
        return keyword;
    }

    /** BEGIN...END 块深度状态；"END IF/LOOP/WHILE/CASE/REPEAT" 是块内语句结束符，不计入深度。 */
    private static final class BlockState {
        private static final Set<String> END_QUALIFIERS =
                Set.of("IF", "LOOP", "WHILE", "CASE", "REPEAT", "FOR");
        private int depth;
        private boolean endPending;

        void onWord(String keyword) {
            if (keyword.isEmpty()) {
                return;
            }
            if ("BEGIN".equals(keyword)) {
                depth++;
            } else if ("END".equals(keyword)) {
                endPending = true;
            } else if (endPending) {
                if (!END_QUALIFIERS.contains(keyword)) {
                    depth = Math.max(0, depth - 1);
                }
                endPending = false;
            }
        }

        void onSemicolon() {
            if (endPending) {
                depth = Math.max(0, depth - 1);
                endPending = false;
            }
        }
    }
}