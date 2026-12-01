# Mapper / SQL 方言 MySQL ↔ AS400 对照与替换指南（2026-11-30）

> **已归档（2026-12-01）**：Mapper 已全部换成 `mapper-as400/*.xml`，MySQL 仅保留给本地开发，本文不再作为上线依据。

> **用途**：上线前提供"当前 MySQL 测试通过的 SQL"与"AS400/Db2 for i 目标 SQL"的逐条对照，
> 并给出**上线时可直接替换/切换**的现成产物与操作步骤。
> **结论**：XML mapper 本身几乎可原样使用；真正需要方言替换的是 4 处手写 SQL，
> 它们已改为由 `SqlDialect` 按 `FAKE_MODE` 自动选择，**上线无需改 Java 源码、无需重打 jar**。

---

## 1. 结论与替换包清单

| 类别 | MySQL（当前测试基线） | AS400 / Db2 目标 | 上线动作 |
| --- | --- | --- | --- |
| `OrderMapper.xml` | `api/src/main/resources/mapper/OrderMapper.xml` | `api/src/main/resources/mapper-as400/OrderMapper.xml`（已提供） | profile 自动切换；或按 §3 替换外部文件 |
| 分页 SQL | `LIMIT ?,?`（MySQL） | `FETCH FIRST n ROWS ONLY`（DB2） | `MybatisPlusConfig` 已按 `fake-mode` 自动切 DbType，无需操作 |
| 登录失败计数 | `LoginAttemptMapper.incrementFailure` | 同一条 SQL（已改成标准 SQL） | 无需替换 |
| 管理页行数限制 | `LIMIT 200` | `FETCH FIRST 200 ROWS ONLY` | `SqlDialect.limit()` 自动切 |
| 令牌版本自增 | `ON DUPLICATE KEY UPDATE` | `MERGE INTO ...` | `SqlDialect` 自动切 |
| 吊销名单 upsert / 时间 | `ON DUPLICATE KEY ... GREATEST` / `NOW(3)` | `MERGE ... CASE` / `CURRENT TIMESTAMP` | `SqlDialect` 自动切 |
| 用户组查询 | `FAKE_USER_GROUP` | `QSYS2.GROUP_PROFILE_ENTRIES` | `GroupQueryService` 已按 fake-mode 自动切 |
| 用户状态查询 | `FAKE_USER` | `QSYS2.USER_INFO.STATUS` | `AuthServiceImpl` 已按 fake-mode 自动切 |
| 迁移脚本 | `C1`–`C20` / `B1`–`B2`（MySQL） | `api/src/main/resources/db/ibmi/*.sql`（已提供） | DBA 按环境侧手册执行；生产 `DB_MIGRATION_ENABLED=false` |

---

## 2. 逐条 SQL 对照

### 2.1 `OrderMapper.xml`（XML mapper）

| 语句 | MySQL 版（当前） | AS400 版（已提供） | 差异说明 |
| --- | --- | --- | --- |
| `selectStats` | `COALESCE(SUM(AMOUNT),0)` + `GROUP BY STATUS` + `ORDER BY STATUS` | **完全相同** | 全是标准 SQL；Db2 for i 支持 `COALESCE` |
| `insertBatch` | `INSERT INTO ORDERS (...) VALUES (...),(...)` 多值 | **完全相同** | IBM i 文档 *Inserting rows using the VALUES clause* 明确支持多行；要求 Db2 for i 7.2+ |
| 分页 | XML 中**禁止**写 `LIMIT/OFFSET/FETCH FIRST` | 同左 | 由 `PaginationInnerInterceptor` 按 DbType 追加，MySQL=`LIMIT`、DB2=`FETCH FIRST` |

> 因此 AS400 版 XML 的 SQL 与 MySQL 版一致，差异只在头部注释与方言说明。
> 若目标 LPAR 版本过旧不支持多值 `VALUES`，把 `insertBatch` 改成 Java 侧逐批单条插入
> （`OrderImportWriter` 已按 500 行分批，改动点仅 `OrderMapper.insertBatch`）。

### 2.2 手写 SQL（已改为自动切换）

| # | 位置 | MySQL SQL | Db2 for i SQL |
| --- | --- | --- | --- |
| 1 | `LoginAttemptAdminServiceImpl.list()` | `... ORDER BY ... LIMIT 200` | `... ORDER BY ... FETCH FIRST 200 ROWS ONLY` |
| 2 | `JdbcTokenVersionStore.bump()` | `INSERT INTO USER_TOKEN_VERSION (USERNAME, VERSION) VALUES (?, 1) ON DUPLICATE KEY UPDATE VERSION = VERSION + 1` | `MERGE INTO USER_TOKEN_VERSION AS T USING (VALUES (CAST(? AS VARCHAR(128)), 1)) AS V (USERNAME, VERSION) ON T.USERNAME = V.USERNAME WHEN MATCHED THEN UPDATE SET VERSION = T.VERSION + 1 WHEN NOT MATCHED THEN INSERT (USERNAME, VERSION) VALUES (V.USERNAME, V.VERSION)` |
| 3 | `JdbcRevokedTokenStore.save()` | `INSERT INTO REVOKED_TOKEN ... ON DUPLICATE KEY UPDATE EXPIRES_AT = GREATEST(EXPIRES_AT, ?)` | `MERGE INTO REVOKED_TOKEN AS T USING (VALUES (CAST(? AS VARCHAR(64)), CAST(? AS TIMESTAMP), CAST(? AS TIMESTAMP))) AS V (JTI, NEW_EXPIRES, DUP_EXPIRES) ON T.JTI = V.JTI WHEN MATCHED THEN UPDATE SET EXPIRES_AT = CASE WHEN T.EXPIRES_AT > V.DUP_EXPIRES THEN T.EXPIRES_AT ELSE V.DUP_EXPIRES END WHEN NOT MATCHED THEN INSERT (JTI, EXPIRES_AT) VALUES (V.JTI, V.NEW_EXPIRES)` |
| 4 | `JdbcRevokedTokenStore.exists()` | `EXPIRES_AT > NOW(3)` | `EXPIRES_AT > CURRENT TIMESTAMP` |

> `GREATEST` 在 Db2 中不可靠，故 CASE 改写；两条 MERGE 的参数个数与 MySQL 版一致，调用方无需改动。

### 2.3 已改成"两方言通用"的 SQL

`LoginAttemptMapper.incrementFailure()` 原依赖 MySQL"SET 子句从左到右求值"，
Db2 按 SQL 标准读旧值会算错锁定阈值。现已把"新 FAIL_COUNT"表达式在两处各写一次，
两边都读旧值、结果一致；**MySQL 与 Db2 共用同一条 SQL，不需要替换**。

```sql
UPDATE LOGIN_ATTEMPT SET
  FAIL_COUNT = CASE WHEN LOCKED_UNTIL IS NOT NULL AND LOCKED_UNTIL <= ? THEN 1 ELSE FAIL_COUNT + 1 END,
  LOCKED_UNTIL = CASE WHEN
    (CASE WHEN LOCKED_UNTIL IS NOT NULL AND LOCKED_UNTIL <= ? THEN 1 ELSE FAIL_COUNT + 1 END) >= ?
    THEN ? ELSE NULL END,
  UPDATE_TIME = ?
WHERE USERNAME = ?
```

---

## 3. 上线替换操作

### 3.1 推荐：profile 自动切换（无需替换文件）

`ibmi` profile 的 `application-ibmi.yml` 已配置：

```yaml
app:
  fake-mode: false
  mybatis:
    mapper-locations: ${APP_MAPPER_LOCATIONS:classpath*:mapper-as400/*.xml}
```

上线时只需按部署手册设置 `FAKE_MODE=false` + `-Dspring.profiles.active=ibmi`（`start.sh` 已固定），
后端会自动加载 AS400 版 mapper；手写 SQL 由 `SqlDialect` 自动切 Db2。**不需要替换 jar 内任何文件。**

### 3.2 备选：上线后替换外部 mapper 文件（发版后也能改）

1. 把现成文件复制到 IBM i：

```sh
mkdir -p /home/iopsdesk/config/mapper-as400
scp api/src/main/resources/mapper-as400/OrderMapper.xml \
    iopsdesk@<host>:/home/iopsdesk/config/mapper-as400/
```

2. 加环境变量（覆盖默认 classpath 位置）：

```text
ADDENVVAR ENVVAR(APP_MAPPER_LOCATIONS) VALUE('file:/home/iopsdesk/config/mapper-as400/*.xml') LEVEL(*SYS) REPLACE(*YES)
```

3. 重启服务：`/QOpenSys/pkgs/bin/sc restart iopsdesk`。
   日志应看到 `OrderMapper` 加载成功；若 namespace 重复会启动失败（说明同时加载了两版，检查路径）。

> 不建议直接改 jar 内部 XML（`zip -u` 改 fat jar）：版本追踪困难，且重启后容易被下次发布覆盖。

### 3.3 上线前验证（在目标 LPAR 上）

```sql
-- Db2 for i：表结构与种子数据（见上线环境侧工作手册 §3）
SELECT COUNT(*) FROM MENU_PERMISSION;
SELECT COUNT(*) FROM ORDERS;

-- Db2 方言语句预演（确认 7.2+ 支持）
SELECT STATUS, COUNT(*) AS CNT, COALESCE(SUM(AMOUNT), 0) AS TOTAL_AMOUNT
FROM ORDERS GROUP BY STATUS ORDER BY STATUS;

MERGE INTO USER_TOKEN_VERSION AS T
USING (VALUES ('ITADMIN', 1)) AS V (USERNAME, VERSION)
ON T.USERNAME = V.USERNAME
WHEN MATCHED THEN UPDATE SET VERSION = T.VERSION + 1
WHEN NOT MATCHED THEN INSERT (USERNAME, VERSION) VALUES (V.USERNAME, V.VERSION);
```

接口冒烟（带登录 Cookie）：

```sh
curl -s -b /tmp/iops.cookie https://<host>/api/v1/orders/stats          # selectStats
curl -s -b /tmp/iops.cookie https://<host>/api/v1/admin/login-attempts  # FETCH FIRST 分页
curl -s -b /tmp/iops.cookie https://<host>/api/v1/notifications/unread-count
```

---

## 4. 风险与边界

| 风险 | 说明 / 处理 |
| --- | --- |
| Db2 for i 版本过低 | 多值 `VALUES` INSERT、`MERGE` 需 7.2+；上线前按 §3.3 预演 |
| 字段名/长度不一致 | DDS 物理文件若截断到 10 字符，必须同步改 Entity `@TableField` |
| CLOB / GRAPHIC 映射 | `REMARK_HTML` 用 CLOB；GRAPHIC(935) 需 JDBC `translate binary=true` |
| 分页上限 | `PaginationInnerInterceptor.maxLimit=100`，MySQL/DB2 行为一致 |
| 控制库仍是 MySQL（路线 A） | 控制面的 `ON DUPLICATE`/`NOW(3)` 走 MySQL 分支，由同一开关自动选择，不受业务库方言影响 |
| 多实例 | SSE 进程内状态，只推本节点；≤60s 轮询兜底（见上线环境侧手册） |

---

## 5. 产物索引

| 产物 | 路径 |
| --- | --- |
| MySQL mapper（已测试） | `api/src/main/resources/mapper/OrderMapper.xml` |
| AS400 mapper（可直接替换） | `api/src/main/resources/mapper-as400/OrderMapper.xml` |
| 方言开关 | `api/src/main/java/com/iopsdesk/config/SqlDialect.java` |
| 分页方言 | `api/src/main/java/com/iopsdesk/config/MybatisPlusConfig.java` |
| mapper 位置配置 | `application.yml` / `application-ibmi.yml` 的 `app.mybatis.mapper-locations` |
| Db2 建表/种子数据 | `api/src/main/resources/db/ibmi/` |
| 部署操作 | `docs/AS400上线部署操作手册.md`、`docs/上线环境侧工作手册-2026-11-30.md` |

> 回归：改动后 `mvn -f api/pom.xml test` → **115 tests / 0 failures**（新增 3 个 Db2 方言用例）。
