> **已归档（2026-11-30）**：本文已被取代，仅作历史追溯，请勿作为当前状态依据。当前状态以 [docs/代码评审与上线缺口分析-2026-11-30.md](../代码评审与上线缺口分析-2026-11-30.md) 为准；索引见 [archive/README.md](README.md)。

# iOpsDesk 全面代码评审报告

> **评审日期**：2026-11-29
> **评审范围**：`api/`（后端）、`web/`（前端）、`docs/` 全部 13 份文档、`README.md`、`req-sales.json`
> **本文定位**：当前项目**唯一**的全面代码评审权威记录。此前的评审/对照文档均已被取代或仅作历史归档，处置建议见本文 §7。
> **验证状态**：以下结论基于逐文件阅读 + 实际运行门禁，非推测。

---

## 目录

- [1. 结论摘要](#1-结论摘要)
- [2. 评审范围与方法](#2-评审范围与方法)
- [3. 项目现状概览](#3-项目现状概览)
- [4. 架构与实现要点](#4-架构与实现要点)
- [5. 问题清单](#5-问题清单)
- [6. 测试覆盖与缺口](#6-测试覆盖与缺口)
- [7. 文档处置：标记与删除建议](#7-文档处置标记与删除建议)
- [8. 优先整改路线图](#8-优先整改路线图)
- [9. 附录：核实命令](#9-附录核实命令)

---

## 1. 结论摘要

### 1.1 总体评价

项目是一个**完成度较高、工程化程度不错**的前后端分离 Demo：双 `SqlSessionFactory` + `RoutingDataSource` 模拟 4 台 AS400、基于 `ACCESS_GRANT` 的三级能力模型、自研带 checksum 的迁移引擎、双 token + httpOnly Cookie 认证、统一响应信封、审计与 traceId、前端列表页壳 `DataTable`、i18n 与路由契约门禁——这些设计都清晰且彼此自洽。

主要短板集中在三方面：

1. **安全纵深不足**：登录锁定可被大小写变体绕过、退出登录不吊销令牌、富文本仅依赖服务端白名单、审计 IP 可被伪造、路由守卫对 LOGIN 级菜单 fail-open。
2. **并发与分页正确性**：审批收件箱先分页后过滤、全局分页上限 100 与业务声称的 200/500 不符、多个前端竞态（权限刷新、表格加载、表单重复提交）、后端多处 check-then-write。
3. **文档严重滞后**：13 份文档中有 4 份已归档、2 份应归档/删除、7 份需更新；**所有文档均未记载最近一次重要架构变更**（菜单/权限/审批/通知下沉到各 LPAR 业务库），README 中 4 个链接指向不存在的文件。

### 1.2 关键数字（实测）

| 项目 | 实际值 | 旧文档常见说法 |
|---|---|---|
| 后端 Java 文件 | 135（含测试） | — |
| 后端单测 | **20**（6 个测试类） | 16（README、前端对照文档、后端对照建议） |
| 前端 Vitest | **15**（4 个 spec） | 15（准确） |
| 前端路由 | **21**（21 个唯一 name） | 20 / 21 |
| i18n 字面量 key | **243**（JSON 叶子 354） | 173 / 239 / 242 |
| `@PreAuthorize` 注解 | **38 处**（均在 Controller，含 1 处类级） | 42 / 46 |
| `@groupChecker` | 0（类已删除） | 大量引用 |
| 迁移脚本 | **13**（common 11 + business 2，C3 缺失） | C1–C11 + B1 |
| `SCHEMA_CHECKSUM` | 独立表（非 `SCHEMA_VERSION` 的列） | "无 checksum" / "加列" |
| docs 文档数 | 13 + README | — |

### 1.3 门禁执行结果

| 命令 | 结果 |
|---|---|
| `mvn -B test`（`api/`） | ✅ BUILD SUCCESS，Tests run: 20, Failures: 0, Errors: 0 |
| `npm run check`（`web/`） | ✅ i18n OK：243 个字面量 key；路由契约 OK：21 条路由 / 21 个唯一 name |
| `npm test`（`web/`） | ✅ 4 files / 15 tests passed |

> 代码可编译、可测试、门禁全绿。下文问题均为**逻辑/安全/可维护性**层面，不影响当前构建。

---

## 2. 评审范围与方法

- 逐文件阅读 `api/src/main/java` 全部 120 个主源码、`api/src/main/resources` 全部配置与 13 个 SQL 迁移、`api/pom.xml`、6 个测试类。
- 逐文件阅读 `web/src` 全部 `.vue`/`.js`（40 + 38）、`scripts/`、`vite.config.js`、`vitest.config.js`、`package.json`、4 个 spec。
- 逐文件阅读 `docs/*.md` 13 份 + `README.md`，并用 `rg` 交叉验证所有链接、数字与权限模型/接口声明。
- 抽查复核了 5 条最高优先级结论（登录大小写、路由守卫、空状态按钮、inbox 分页、表单重复提交），确认无误后写入本文。
- 实际运行前后端门禁（见 §1.3）。

未发现源码中的 `TODO/FIXME/XXX/HACK` 标记；未发现用户输入拼接的 SQL 注入（动态 SQL 均使用 `#{}` 或 MyBatis-Plus 条件构造器）；未发现未清理的监听器/定时器/观察器。

---

## 3. 项目现状概览

### 3.1 技术栈

| 领域 | 选型 |
|---|---|
| 后端 | Java 17 + Spring Boot 3.3.5 + Maven，无 JPA/Hibernate |
| 持久层 | MyBatis-Plus 3.5.7：`BaseMapper` 单表 CRUD + `OrderMapper.xml` 复杂查询 |
| 数据库 | MySQL 8 模拟 4 台 AS400；控制库 `iopsdeskdb` + 4 个业务库；目标 Db2 for i / JTOpen `jt400:21.0.4:native-java11` |
| 分页/锁/审计 | `PaginationInnerInterceptor`（按 `fake-mode` 切 MySQL/DB2）、`@Version`、`MetaObjectHandler` |
| 导入导出 | FastExcel 1.3.0 + PDFBox 3.0.3（classpath 中文字体） |
| 认证 | jjwt 0.12.6 双 token（30 分钟 / 7 天）+ httpOnly Cookie + 多密钥 kid 轮换 |
| 安全 | jsoup 1.18.1 白名单 sanitize、`LOGIN_ATTEMPT` 防暴破、Caffeine 缓存主动失效 |
| 前端 | Vue 3.5 + Vite 5 + Router 4 + Pinia 2 + axios + Element Plus 2.9（按需自动导入）+ wangEditor 5 + ECharts 5 |

### 3.2 目录规模

```
api/  135 个 Java 文件（其中 src/test 6 个测试类）  + 2 个 mapper XML + 13 个 SQL 迁移
web/   40 个 .vue + 38 个 .js/.ts（含 4 个 spec、2 个门禁脚本）
docs/  13 份 Markdown + 本文
```

### 3.3 后端模块

`common`（响应/错误码/异常/文案热加载）、`config`（双 SqlSessionFactory、路由数据源、迁移、缓存、traceId、审计、方法安全、启动一致性巡检、异步上下文传播）、`module`：`auth`/`order`/`inventory`/`monitor`/`access`/`menu`/`notification`/`audit`/`admin`/`system`。

### 3.4 前端结构

`router`（21 条路由 + 三级 `accessLevel` 守卫）、`stores`（`menu`/`tags`/`server`）、`api`（10 个薄封装 + `request.js` 拦截器）、`layout`、`components`（14 个）、`composables`（6 个）、`utils`、`i18n`（zh/en 各 408 行）、`views`（22 个）、`scripts`（2 个门禁）。

---

## 4. 架构与实现要点

### 4.1 后端：双工厂与 LPAR 路由

- `DataSourceConfig` 手工构建 1 个控制池 + 4 个业务池，`RoutingDataSource` 以 `ServerContextHolder` 的 ThreadLocal 为 key 切换。
- `MybatisFactoryConfig` 构造两个 `SqlSessionFactory`：`controlSqlSessionFactory`（auth + audit）与 `@Primary businessSqlSessionFactory`（order/inventory/monitor/menu/access/notification）。
- `ServerRoutingFilter` 从 httpOnly Cookie `AS400_SERVER`（或匿名时的 `X-AS400-Server` 头）解析 LPAR；`ContextPropagatingTaskDecorator` 把 MDC、SecurityContext、LPAR key 传播到 `@Async` 线程。
- `DatabaseMigrationRunner` 自研迁移：`C*.sql` 在控制库与各业务库各执行一次，`B*.sql` 只在业务库执行；按库维护 `SCHEMA_VERSION` + 独立 `SCHEMA_CHECKSUM` 表，脚本被修改会拒绝启动；`splitStatements()` 支持 `BEGIN…END` 深度解析。

### 4.2 权限模型（当前真实状态）

- 数据模型：`MENU_PERMISSION`（`ZONE=PUBLIC/WORK/OPS`，`LEVEL=0/1/2`）+ `ACCESS_GRANT`（用户/组 × 菜单 × `USE`/`GRANT`，支持 `*` 通配与过期）+ `ACCESS_REQUEST` + `ACCESS_APPROVER`。
- 能力计算 `AccessEvaluator`：PUBLIC → 2；`max(EVERYONE, GROUP)`；个人 `NONE` 覆盖为禁用；祖先继承；带 Caffeine 缓存。
- 接口鉴权：HTTP 层默认 `.anyRequest().authenticated()`，白名单仅登录/刷新、`GET /menus`、`GET /servers/options`、`/error`、`OPTIONS`；业务接口 38 处 `@PreAuthorize("@access.canUse('…')")`。
- 已删除的旧模型：`ACCESS_LEVEL`/`ALLOWED_GROUPS`/`REQUIRE_USER_GRANT`/`SUPER_ADMIN`/`DEMO_USER_MENU`（C9），`GroupChecker`/`SuperAdminChecker`/`DemoMenuGrantService`。

### 4.3 最近一次架构变更（**所有旧文档均未记载**）

> 这是本次评审发现的最重要的"文档—代码"断层，务必以本节为准。

- 菜单、授权、审批、用户组、通知已从控制面**下沉到每台 LPAR 的业务库**：`ControlMapperScanConfig` / `BusinessMapperScanConfig` 的注释明确了这一点，`C*.sql` 在 4 个业务库各跑一遍。
- 新增 `B2__lpar_menu_difference.sql`：故意在 CNA 撤销 `LOCATION`、在 HK 撤销 `SALES_REPORT/FIN_REPORT`、在 HKD 撤销 `MONITOR_PERF`，用于验证"切换 LPAR 后菜单与权限整体刷新"。
- 新增 `C12__audit_server.sql`：审计表增加 `SERVER` 列，审计保持全局集中但每条自带 LPAR 标识。
- `ServerController`：切换时校验 `@access.canUse("SYSTEM")`（方法内调用）、允许切回登录 LPAR 的逃生通道、按目标机 `existsEnabled(target, user)` 校验用户、调用 `authService.reissue()` 重签 token。
- 新增匿名接口 `GET /api/v1/servers/options`，供登录页拉取 LPAR 列表。

因此，任何"切换服务器不影响菜单/权限"的说法都已失效。

### 4.4 前端：启动与鉴权链路

- `main.js` 先 `await menuStore.fetchMenus()` 再挂载应用；登录态**完全来自后端**，不读 localStorage。
- `api/request.js`：axios `baseURL='/api/v1'`、`withCredentials=true`、20s 超时；响应拦截器解信封、处理 blob 下载、结构化错误 + `x-trace-id`，并对 401 做单例刷新。
- 路由守卫：`PUBLIC` 直接放行；`LOGIN` 检查登录态 + 菜单 `canAccess`；`GROUP` 每次重新拉权限并校验菜单存在。
- 门禁：`check-i18n.mjs` 扫描字面量 `t('…')` 并要求 zh/en 同时存在；`check-routes.mjs` 校验路由 name 唯一、`menuKey` 大写及 i18n key 存在。

---

## 5. 问题清单

> 编号前缀：`B`=后端，`F`=前端。严重度：**P0**=安全/权限/数据正确性，应优先修复；**P1**=功能缺陷/竞态/性能；**P2**=可维护性/规范。

### 5.1 安全与权限（P0）

| 编号 | 位置 | 问题 | 建议 |
|---|---|---|---|
| B-01 | `api/.../auth/service/impl/AuthServiceImpl.java:67,70-71,78-80,181-202` | 登录锁定查找用 `username.trim()`，**未转大写**；而 `validateSignon` 与 `buildTokens` 均转大写。攻击者交替使用 `SALES1`/`sales1`/`Sales1` 可获得独立失败计数，**永不触发锁定**。 | 入口统一 `toUpperCase(Locale.ROOT)`，`LOGIN_ATTEMPT.USERNAME` 存规范值。 |
| B-02 | 同上 `:70-85,181-202` | 失败计数的 select-then-update/insert 非原子，并发失败登录会丢失计数。 | 用带条件的 `UPDATE … SET FAIL_COUNT=FAIL_COUNT+1` 或 DB 唯一键 + 乐观重试。 |
| B-03 | `api/.../auth/controller/AuthController.java:61-67`；`AuthServiceImpl.java:90-96` | 退出登录只清 Cookie，无 jti/黑名单/token 版本；`refresh()` 接受任何仍有效的 refresh token。被盗 refresh token 在退出后仍可用 7 天。 | 引入 token 版本或 jti 黑名单（可按用户版本号实现，成本更低）。 |
| B-04 | `api/.../module/audit/aspect/AuditLogAspect.java:94-103` | 审计 IP 直接信任 `X-Forwarded-For`，可被伪造。 | 仅从可信代理链解析，或使用 `RemoteAddr` + 可配置可信代理列表。 |
| B-05 | `api/.../config/SecurityConfig.java:43` | Cookie 认证下 `csrf().disable()`；目前靠 `SameSite=Strict` 缓解，一旦放宽或代理改写 Cookie 即有 CSRF 风险。 | 保持 Strict，并在网关/部署文档中标为不可更改的安全前提；或对写接口加 CSRF token。 |
| B-06 | `api/src/main/resources/application.yml:73-75`；`application-ibmi.yml:22-25` | `COOKIE_SECURE` 默认 `false`，只有显式启用 `ibmi` profile 才为 `true`。生产若忘记切 profile 会下发非 Secure Cookie。 | 默认值改为 `true`，仅本地开发显式覆盖为 `false`。 |
| B-07 | `api/.../auth/service/impl/AuthServiceImpl.java:158-163`；`C1__control.sql:116-122` 等 | 模拟环境明文存储/比对密码 `123456`。Demo 可接受，但必须确保不会进入生产配置。 | 在 `fake-mode=true` 时强制拒绝非本地 profile，或改为哈希比较。 |
| B-08 | `web/src/router/index.js:157-168` | **LOGIN 级守卫 fail-open**：仅当菜单存在且 `canAccess===false` 才拦截；菜单条目缺失时直接放行。GROUP 级则正确拒绝。 | 与 GROUP 统一：菜单缺失时也拒绝（或明确区分"无需菜单的 LOGIN 路由"并显式声明）。 |
| B-09 | `web/src/views/Orders.vue:76-80`（`v-html="row.remarkHtml"`）、`components/RichEditor.vue:25-34`、`styles/common.css:139-141`、`views/Help.vue:9` | 富文本直接 `v-html`。后端 `JsoupSanitizer` 已做白名单，当前路径不可利用；但前端零清洗，任何历史脏数据/备用接口/safelist 变更都会变成存储型 XSS。 | 渲染前用 DOMPurify 等做**客户端二次清洗**（纵深防御）。 |
| B-10 | `api/.../module/system/filter/ServerRoutingFilter.java:32-36` | 匿名请求可用 `X-AS400-Server` 头选择 LPAR。当前只返回 PUBLIC 菜单，影响低。 | 匿名请求固定到默认 LPAR。 |
| B-11 | `api/.../auth/jwt/JwtTokenProvider.java:51-79,111-128` | JWT 无 `iss`/`aud` 校验，密钥在 `@PostConstruct` 后不可撤销。Demo 可接受。 | 生产化时补 `issuer/audience`，并支持按 kid 停用。 |

### 5.2 正确性与并发（P1）

| 编号 | 位置 | 问题 | 建议 |
|---|---|---|---|
| B-12 | `api/.../config/MybatisPlusConfig.java:23-26`；`AccessController.java:83-84,96-97`；`AccessRequestService.java:244,268` | 全局 `maxLimit=100` 静默截断；接口声称默认 200、服务允许 500。调用方拿到的永远最多 100 条且无提示。 | 统一上限（提高 maxLimit 或让分页参数与之一致），并在响应中返回 `total`。 |
| B-13 | `api/.../access/service/AccessRequestService.java:269-295` | **inbox 分页对象错误**：`selectPage` 只按 `status=PENDING` 分页，之后才在 Java 中按审批人范围过滤。审批人可见的申请可能在后续页，当前页为空。 | 把审批范围条件下推到 SQL（或先筛出可见 ID 再分页）。 |
| B-14 | `api/.../admin/controller/AdminController.java:87-92`；`AdminServiceImpl.java:154-158`；`dto/RouteSyncDTO.java:7-9` | `/admin/routes/sync` 缺 `@Valid`，`menuKey` 为 null 时 `dto.getMenuKey().trim()` 抛 NPE → 500。 | 加 `@Valid` + `@RequestBody`，并对 null 做防御。 |
| B-15 | `api/.../access/service/AccessGrantService.java:68,281-286` | 非法 `expireAt` 触发 `DateTimeParseException`，落到底层 500 而非 400。 | 捕获并抛 `BusinessException(PARAM_ERROR)`。 |
| B-16 | `api/.../common/ErrorCodeRegistry.java:60-68` | 文案热加载先 `clear()` 后 `putAll()`，并发读者可能瞬时看到空表。 | 构造新 Map 后原子替换 `volatile` 引用。 |
| B-17 | `api/.../module/access/controller/AccessController.java:72-114`；`AccessRequestService.java:101,124,186,209` | 提交/取消/审批/拒绝同时有 `@AuditLog` 和服务内手写审计，**每个操作记两次**（其中一次无 traceId）。 | 保留一处（建议只保留 `@AuditLog`），或在服务内审计时补齐 trace。 |
| B-18 | `api/.../config/MybatisPlusConfig.java:15-29`；`MybatisFactoryConfig.java:25-56` | 分页拦截器的 `DbType` 按 `fake-mode` 全局二选一，却被两个工厂共用。真实 IBM i 部署若控制库仍为 MySQL，控制库分页会生成 DB2 SQL。 | 为两个工厂各配一个分页拦截器。 |
| B-19 | `api/.../config/IdBackfillVerifier.java:40-72` | 启动探针插入 `ORDERS` 后单独 DELETE，无事务；DELETE 失败会残留 `PROBE` 订单。 | 包在事务中，或使用独立探针表。 |
| B-20 | `api/.../module/notification/entity/Notification.java:11-13`；`BusinessMapperScanConfig.java:18`；`C7__notification.sql` | 实体注释称"控制面表，落在 iopsdeskdb"，但 mapper 被业务工厂扫描 → 通知按 LPAR 隔离、切换服务器即换一套。与"顶栏通知中心"语义冲突。 | 明确设计意图：若需全局通知，把 mapper 移到控制面并让 `C7` 只跑控制库。 |
| B-21 | `api/.../admin/service/impl/AdminServiceImpl.java:39-62,64-89,139-150` | `createMenu` 对 key 转大写，`updateMenu`/`deleteMenu` 用原始路径参数；小写 key 导致"菜单不存在"/空删除。 | 三个入口统一规范化。 |
| B-22 | `api/.../order/service/impl/OrderServiceImpl.java:90-109` | `OrderUpdateDTO.remarkHtml` 为 null 时 MyBatis-Plus 忽略该列，**无法清空富文本**。 | 用 `UpdateWrapper.set("remark_html", "")` 显式置空。 |
| B-23 | `api/.../inventory/service/impl/InventoryServiceImpl.java:89-92,147-150` | 库存/库位删除不检查存在性，删除不存在的记录也返回成功（与 Order 等不一致）。 | 统一返回 404 或明确的业务码。 |
| B-24 | `api/.../common/GlobalExceptionHandler.java:82-114,119-126` | 缺 `MethodArgumentTypeMismatchException` 处理，`GET /orders/abc` 落到通用 500 而非 400。 | 增加参数类型转换异常处理。 |
| B-25 | `api/.../common/GlobalExceptionHandler.java:34-86` | 业务错误统一返回 **HTTP 200**（靠 body `code` 区分），监控/网关无法按状态码识别失败。 | 按错误类型返回 400/401/403/404/409；前端已按 `code!==0` 处理，可兼容。 |
| B-26 | `api/.../config/DatabaseMigrationRunner.java:90-143` | 多实例同时启动时都尝试写 `SCHEMA_VERSION`，失败方因唯一键冲突启动失败，无分布式锁。 | 加 DB 级锁或 `INSERT … ON DUPLICATE KEY`/`LOCK TABLES`。 |
| B-27 | `api/.../access/service/AccessGrantService.java:60-96,186-279` | `upsert()` 是循环内 select-then-write，并发授权可能 `DuplicateKeyException` 并回滚整批。 | 用唯一键 + upsert 语义。 |
| F-01 | `web/src/components/DataTable.vue:46` vs `:136-141` | 空状态"重置"按钮判断的是原始 prop `emptyReason`（默认 `''`），而文案用计算属性 `reason`。有筛选时文案是"没有匹配的结果"，但**重置按钮永远不出现**。 | 改为 `v-if="reason === 'no-result'"`。 |
| F-02 | `web/src/router/index.js:94`；`components/TagsView.vue:92`；`views/AccessManage.vue`（无 `defineOptions`） | `AccessManage` 的缓存名是 `'access-manage'`，但组件推断名为 `'AccessManage'`，`<keep-alive :include>` 匹配不上，页面实际未被缓存。 | 补 `defineOptions({ name: 'access-manage' })`。 |
| F-03 | `web/src/views/RouteManage.vue:54-86`；`DataTable.vue:39` | `el-dialog` 放在 `DataTable` 默认插槽内，而该插槽位于 `<el-table>` 内 → 结构非法，可能触发 Element Plus 警告/布局异常。 | 把对话框移到 `DataTable` 之后。 |
| F-04 | `web/src/stores/menu.js:65-72`；`layout/index.vue:93-98` | `logout()` 吞掉接口错误后仍 `await fetchMenus()`；`handleLogout()` 无 try/catch，菜单拉取失败时成功提示与跳转都被跳过。 | 加 try/finally：无论接口结果都清理本地状态并跳转。 |
| F-05 | `web/src/main.js:26-28` | 启动 `fetchMenus().catch(() => {})` 静默吞错：后端不可用时直接以"未登录"态挂载，无错误提示。 | 至少记录/展示一次性错误横幅。 |
| F-06 | `web/src/router/index.js:175-180`；`stores/menu.js:50-62`；`main.js:25-32` | 每次 GROUP 导航都 `fetchMenus()`，无去重/时序保护；并发导航与启动拉取可能乱序覆盖为新/旧权限，`loading` 是单一共享布尔。 | 缓存 in-flight Promise（与 token 刷新同样处理）+ 请求序号。 |
| F-07 | `web/src/composables/useTablePage.js:54-76`；`views/Orders.vue:228-230,345-346`；`utils/useServerReload.js:4-8` | 多个 `load()` 并发（翻页 + 切服务器 + `refreshAll`）无序号/取消，旧响应可覆盖新数据，`loading` 提前关闭。 | 加 requestId 或 `AbortController`。 |
| F-08 | `web/src/composables/useFormDialog.js:55-73` | `saving` 在 `await formRef.validate()` **之后**才置 true；验证期间快速双击可重复提交。现有测试只覆盖了"saving 已为 true"的情形。 | 把 `saving=true` 移到校验之前。 |
| F-09 | `web/src/composables/useTablePage.js:33-45,104-119`；`views/AccessManage.vue:604-615` | 缓存视图复用 setup 状态，URL query 只在 setup/`onMounted` 读取；带不同 `?menuKey=`/筛选再次进入同一路由不会重新应用。 | 增加 query watcher 或 `onActivated`。 |
| F-10 | `web/src/api/request.js:55-64`；`stores/menu.js:74-80` | 刷新失败后清空 store，但**不跳转也不提示**；停留在已渲染的 GROUP 页面仍能看到敏感数据，且 `clearState()` 未重置 `loading`。 | 统一触发登出跳转 + 提示。 |
| F-11 | `web/src/stores/server.js:62-75`；`layout/LayoutHeaderActions.vue:232-251` | `switchTo()` 先改 `current`/`servers` 再拉菜单；菜单刷新失败时 LPAR 状态已变，catch 只拉服务器列表，导致状态不一致且吞掉成功提示。 | 先拉菜单成功后才提交状态变更。 |
| F-12 | `web/src/api/request.js:29-32`；`utils/download.js:1-9` | Blob 响应绕过信封校验；若 200 错误信封以 blob 返回，会被下载成 `orders.xlsx/.pdf` 而不报错。 | 对 blob 响应检查 `Content-Type`/响应头中的业务码。 |

### 5.3 性能与 N+1（P1/P2）

| 编号 | 位置 | 问题 |
|---|---|---|
| B-28 | `api/.../admin/service/impl/AdminServiceImpl.java:114-137` | `validateSubtreeZone()` 在 BFS 循环内逐节点查 `menuPermissionMapper.selectList`（N+1）。 |
| B-29 | `api/.../access/service/AccessRequestService.java:279-295,297-316` | `inbox()` 每行调 `AccessEvaluator.evaluate()` + `queryGroups()`；审批后 `evictAll()` 清空缓存，下一页列表重新逐行查询。 |
| B-30 | `api/.../access/service/AccessGrantService.java:128-140` | `revokeByMenu()` 循环逐条 UPDATE，可改为一条条件批量更新。 |
| B-31 | `api/.../access/service/AccessApproverService.java:148-179` | `addApprovers()` 循环调用 `addApprover()`，每个先 SELECT 再 INSERT/UPDATE，2N 条语句。 |
| B-32 | `api/.../order/service/impl/OrderServiceImpl.java:126,142,188-225` | Excel/PDF 导出 `selectList(null)` 全量加载无上限；20MB 导入也在内存中处理，存在内存风险。 |
| B-33 | `api/.../admin/service/impl/AdminServiceImpl.java:61,88,149,187,196-202` | 单台 LPAR 的菜单编辑清空**全局** `menus`/`effectiveAccess` 缓存（4 台全部），正确但过度惩罚；可按 server 作用域失效。 |

### 5.4 可维护性、死代码与配置（P2）

| 编号 | 位置 | 问题 |
|---|---|---|
| B-34 | `DataSourceConfig.java:58-69` 与 `DatabaseMigrationRunner.java:68-76` | 重复的 `CREATE DATABASE IF NOT EXISTS` 逻辑。 |
| B-35 | `AccessEvaluator.java:290-299` 与 `MenuPermissionServiceImpl.java:92-104` | 两处用同一个缓存 key `ServerContextHolder.cacheKey("all")` 加载同一菜单集，实现重复、易漂移。 |
| B-36 | `AdminController.java:97-105`、`AdminServiceImpl.java:196-202`、`AccessEvaluator.java:124-139` | 三套缓存清理实现覆盖范围不同；`evict(username)` 名为按用户、实则清空整个缓存。 |
| B-37 | `application-ibmi.yml:3-14` | `spring.datasource.*`/Hikari 配置是死配置：`DataSourceConfig` 手工建池，只读 `DB_POOL_MAX_SIZE`。 |
| B-38 | `application.yml:19-24` | `mybatis-plus.type-aliases-package`/`configuration.log-impl` 未生效：两个工厂手工构造 `MybatisConfiguration`。 |
| B-39 | `AccessGrantService.java:98-126`、`AccessApproverService.java:44-47,198-200`、`AccessChecker.java:27-29,39-41`、`MenuPermissionService.java:13,16,19`、`GroupQueryService.java:76-81` | 6+ 个未被任何调用方使用的 public 方法（死代码）。 |
| B-40 | `db/migration/common/` | 迁移版本从 C2 直接跳到 C4，缺 `C3__*.sql`，需确认是历史删除还是脚本丢失。 |
| B-41 | `DataSourceConfig.java:65-66`、`DatabaseMigrationRunner.java:72-73` | 配置驱动的库名直接拼进 DDL（反引号）；配置可信，风险低。 |
| F-13 | `stores/menu.js:5-12`、`stores/server.js:4-9` | `payloadOf()` 信封解包逻辑重复。 |
| F-14 | `views/PermissionManage.vue:86-90`、`views/AccessManage.vue:360-365` | 两个近似 `statusType()`，对 `APPROVED` 的归类不同。 |
| F-15 | 全前端 47 处 `ElMessage.error/warning` | 无统一 `showApiError(error, fallbackKey)`；`request.js` 捕获的 traceId 从未展示给用户。 |
| F-16 | `views/MonitorJob.vue:30-40`、`MonitorPerf.vue`、`MonitorMsg.vue`、`MonitorSys.vue` | 4 份复制粘贴的 `load()`，仅 API 调用与文案不同。 |
| F-17 | `api/auth.js:11-13`；`layout/LayoutSidebar.vue:55`；`constants/dict.js:65-71`；`utils/tagType.js:9-12`；`views/Home.vue` | 死导出/死事件/未用字典与 tag map/孤儿视图 `Home.vue`（路由用的是 `Dashboard.vue`）。 |
| F-18 | `zh-CN.json`/`en-US.json` | 约 20 个未使用的 locale key（如 `common.fromCache`、`header.notifications`、`admin.*` 旧字段、`dict.adminType` 等）。 |
| F-19 | `views/Login.vue`、`System.vue`、`Help.vue`、`About.vue`、`NotFound.vue`、`SalesReport.vue`、`FinReport.vue`、4 个 Monitor 页 | 大量中文硬编码未走 `t()`；`check-i18n.mjs` 只检测字面量 key，无法发现。 |
| F-20 | `i18n/index.js:8,26`、`useTheme.js:24-25,37-38`、`stores/tags.js:8,16,101`、`useColumnSettings.js:14,22`、`layout/index.vue:66-67` | `localStorage` 无 try/catch；受限浏览模式下模块求值或写入会抛异常导致白屏。 |
| F-21 | `router/index.js:202-204` | `document.title` 用原始中文 `meta.title`，切到英文后标签页仍是中文。 |
| F-22 | `components/RecursiveMenu.vue:55-58`、`components/TagsView.vue:76-79` | 后端下发的 `menuName` 不随语言切换，侧栏只部分国际化。 |
| F-23 | `views/MenuManage.vue:201-231` | `treeSelectData` 是关键字过滤后的树，父菜单选择器无法选到搜索结果之外的节点。 |
| F-24 | `views/Orders.vue:317-343` | `importResult` 在新导入前未重置，重开弹窗会短暂显示上次结果。 |
| F-25 | `components/RichEditor.vue:30-34` | `MENU_CONF` 为空但默认工具栏允许图片上传，未配置上传端点，图片插入实际不可用。 |
| F-26 | `scripts/check-i18n.mjs:33` | 正则只匹配字面量 `t('…')`，漏掉 `$t`/`tc`/模板串/计算 key；不报告未使用 key；还扫描测试文件。 |
| F-27 | `scripts/check-routes.mjs:8,29` | 基于源码文本正则解析路由，属性顺序变化或新增嵌套 meta 会静默漏检；不校验 lazy import 目标是否存在、不校验重复 path。 |
| F-28 | `scripts/check-i18n.mjs:8`、`check-routes.mjs:14` | 使用 `import.meta.dirname`（Node ≥ 20.11），但 `package.json` 未声明 `engines`。 |
| F-29 | `vitest.config.js:4-10` | 独立配置而非 `mergeConfig(viteConfig, …)`；自动导入/组件插件缺失，未来组件测试行为与 dev/build 不一致。 |
| F-30 | `layout/index.vue:32`、`stores/tags.js:59-63` | `<keep-alive :max="20">` 但 `cachedViews` 无上限，旧标签仍显示/被列出但实际不再缓存。 |
| F-31 | `styles/responsive.css:17-18` | ≤768px 侧栏 `display:none` 且无替代导航，小屏下应用不可导航。 |
| F-32 | `components/TagsView.vue:188-195` | `addTag()` 在挂载时执行两次（immediate watch + onMounted），因 `addView` 去重而无害但冗余。 |

### 5.5 值得肯定的实现

- 后端无用户输入 SQL 注入；参数校验、统一异常信封、`@Version` 乐观锁、事务性批量导入、traceId 贯穿日志与响应均到位。
- 前端所有监听器/定时器/ResizeObserver 均在卸载时清理（DataTable、ChartPanel、TagsView、LayoutHeaderActions、useServerReload、RichEditor）。
- `check-i18n` / `check-routes` 门禁真实有效，能阻断 key 缺失与路由 name 重复。
- 权限巡检 `PermissionConsistencyChecker` 在启动时校验 `@PreAuthorize` 引用的菜单键存在性与叶子性，是很好的防错设计。
- 审计通过 `@Async` + `ContextPropagatingTaskDecorator` 传播 MDC/SecurityContext/LPAR，异步链路完整。

---

## 6. 测试覆盖与缺口

### 6.1 现有测试

| 端 | 测试类 | 用例 | 覆盖 |
|---|---|---|---|
| 后端 | `AccessEvaluatorTest` | 7 | PUBLIC 无需授权、组+个人叠加、个人 NONE 覆盖/禁用、通配超管、过期授权忽略、祖先继承、cap 映射 |
| 后端 | `JwtTokenProviderTest` | 2 | access/refresh 类型隔离、多密钥轮换、过期时间 |
| 后端 | `MenuPermissionServiceImplTest` | 4 | 匿名仅 PUBLIC、层级可见性、空目录剪枝、超管标记 |
| 后端 | `NotificationServiceImplTest` | 5 | 分页/VO 映射、按用户标记已读、全部已读幂等、未读数 |
| 后端 | `PdfFontTest` | 1 | 中文字体 classpath 加载与 PDF 渲染 |
| 后端 | `JsoupSanitizerTest` | 1 | 移除 script/javascript:，保留安全链接 |
| 前端 | `useTablePage.spec.js` | 4 | 加载/搜索/重置/失败清理 |
| 前端 | `useFormDialog.spec.js` | 4 | 编辑映射、提交、onSuccess 容错、saving 去重 |
| 前端 | `useConfirmDelete.spec.js` | 4 | 行级 loading、取消、重复删除、onSuccess 容错 |
| 前端 | `useColumnSettings.spec.js` | 3 | 默认值、持久化、重置 |

### 6.2 主要缺口

- **后端**：无 Controller/安全过滤器/Cookie 测试；无数据源路由与 LPAR 隔离测试；无迁移 runner/checksum 测试；无审计切面与异步上下文传播测试；无 `AuthServiceImpl` 锁定/签注/竞态测试；无 `AccessRequestService`/`AccessGrantService` 事务流程测试；无 inventory/order/monitor 服务测试；无 `GlobalExceptionHandler` 与缓存失效测试。
- **前端**：无路由守卫/`menuKey` 授权测试（直接对应 B-08/B-06）；无 Pinia store 测试；无 axios 拦截器与 401 刷新测试（对应 F-10）；无 i18n 持久化测试；无组件测试（对应 F-01/F-02）；无视图测试；无 `v-html` 清洗路径测试（对应 B-09）。
- **工具链**：无对 `check-i18n.mjs`/`check-routes.mjs` 本身的测试（对应 F-26/F-27）。

建议优先补齐：登录锁定大小写与并发、审批 inbox 分页过滤、路由守卫 fail-open、401 刷新失败跳转、表单重复提交这 5 类回归测试。

---

## 7. 文档处置：标记与删除建议

### 7.1 文档体系建议

建议把 `docs/` 整理为两层：

```
docs/
├── CODE_REVIEW.md                      ← 本文（全面评审，唯一权威）
├── 未完成事项与文档一致性核查.md        ← 状态/待办索引（需补 §7.3 的增量）
├── 菜单权限与申请审批体系-实施核查与CodeReview.md ← 权限专项核查（需更新）
├── iOPSDesk DEPLOYMENT.md               ← 运维手册（需更新环境变量名）
├── 前端对照文档.md / 后端对照建议.md     ← 工程对照记录（需更新状态）
├── 后端架构与AS400平台迁移部署指南.md    ← 迁移实施清单（需更新 LPAR 变更）
└── archive/                            ← 新建：历史归档，全部加横幅
    ├── 项目架构与代码评审总结.md
    ├── 菜单权限控制逻辑设计.md
    ├── MySQL模拟环境说明.md
    ├── 本地启动与测试指南.md
    ├── 后端对照表.md
    └── 前端对照表.md（或直接删除）
```

### 7.2 逐文件判定表

| 文件 | 判定 | 理由与动作 |
|---|---|---|
| `README.md` | **已就地修复（部分仍待更新）** | 本次已修复 4 个失效链接、文档索引、单测数（16→20）、"切换不影响权限"表述、HTTP 错误语义与 E2E 残留说明。**仍待更新**：演示账号只列 5 个（实际 ≥9）；API 表缺 `/access/*`、`/admin/access/*`、`/servers/options`；菜单结构仍用旧 PUBLIC/LOGIN/GROUP 表述。 |
| `docs/CODE_REVIEW.md`（本文） | **新增 / 当前权威** | 唯一全面评审记录。 |
| `docs/iOPSDesk DEPLOYMENT.md` | **更新（中）** | 环境变量 `AS400A_URL`/`AS400B_URL` 已废弃（实际 `AS400_HOST`/`AS400_SERVER_HOSTS`/`AS400_URL_TEMPLATE`）；引用不存在的 `dev` profile；迁移已含 `SCHEMA_CHECKSUM`。其余与实际脚本一致。 |
| `docs/后端架构与AS400平台迁移部署指南.md` | **更新（高）** | 核心论断"菜单/权限/审批/通知全走控制面固定库"已被 LPAR 下沉推翻；checksum 由列改为独立表；`splitStatements()` 已支持 `BEGIN…END`；白名单/注解状态变化；迁移只写到 C8/C10/C11，缺 C12/B2；引用机器绝对路径。 |
| `docs/本地启动与测试指南.md` | **保留（已归档）** | 已有 2026-11-29 归档横幅，仅作历史。横幅本身写"C1–C11"也已过时（现 C12+B2），且"reload 接口已删除"不实（该接口仍在）。README 不应再把它列为"详细启动命令"当前指南。建议移入 `archive/`。 |
| `docs/MySQL模拟环境说明.md` | **保留（已归档）** | 已有归档横幅，§6 已声明以迁移指南为准。横幅中"reload 接口已删除"不实；行 188 的 `DEPLOYMENT.md` 链接失效；未覆盖 B2。README 不应再标为"重要"。建议移入 `archive/`。 |
| `docs/未完成事项与文档一致性核查.md` | **更新（高）** | 仍是最佳待办索引，但其自身建议的更新大多未落实。需补"2026-11-29 晚期变更"增量：LPAR 权限下沉、C12/B2、`/servers/options`、切换逃生通道与 token 重签、新计数（20/243/21/38）。 |
| `docs/菜单权限控制逻辑设计.md` | **保留（已归档）** | 横幅准确说明旧模型已删除。可选：标题去掉"（待 Review）"以免误解；移入 `archive/`。 |
| `docs/项目架构与代码评审总结.md` | **保留（已归档）** | 横幅准确；但 §6 仍列 3 个不存在的文档，归档副本中也应删除或划线。移入 `archive/`。 |
| `docs/菜单权限与申请审批体系设计.md` | **更新（中）** | 设计内容仍有价值，但**未标注"已实现"**，读者会当成提案。API 路径缺 `/v1`（`/api/access/*` → `/api/v1/access/*`）；"46 处鉴权"实际 38；P4 删除旧模型已完成；未记载权限按 LPAR 隔离。 |
| `docs/菜单权限与申请审批体系-实施核查与CodeReview.md` | **更新（高）** | 权限专项权威文档但有几处硬伤：白名单漏 `GET /servers/options`；把 server switch 描述为注解 `@access.canUse`，实际是方法内调用 + 逃生通道 + `existsEnabled` + token 重签；迁移 C11→C12/B2；i18n 239/242→243。 |
| `docs/前端对照表.md` | **可删除（或移入 archive 并加横幅）** | 已被 `前端对照文档.md` 明确取代；且"通知是 mock""审批未实现""用户单独授权/超管"等结论均已错误。**本次已加归档横幅**。无历史比对需求可直接删除。 |
| `docs/前端对照文档.md` | **更新（中）** | 行 7 链接 `前端增强计划.md` 失效；计数 173/20/16 已过时；§3.6/§5.x 仍描述已删除的权限模型与"审批未实现"；行 247 的 42 处注解实际 38。 |
| `docs/后端对照表.md` | **归档（建议移入 archive，不直接删）** | 时点快照，含大量已失效状态（`permitAll`、4 个测试、无 checksum、无审批、通知 mock、42 处注解）。**本次已加快照横幅**，并指向 `后端对照建议.md` §13 作为状态源。有历史比对价值，建议保留在 `archive/`。 |
| `docs/后端对照建议.md` | **更新（中）** | §13 待办 #1/#5/#14/#17 实际已完成/部分完成；§1/§3/§4/§5/§16 仍描述旧模型；测试数 16→20；§16 列的 `/admin/user-grants`、`/admin/super-admins` 已删除。保留 backlog 结构，刷新状态列。 |
| `web/test-results/`（非文档） | **删除** | Playwright/E2E 已从依赖、配置、脚本中移除，此处仍残留 5 组 `error-context.md` + `trace.zip` + `.last-run.json` 共 11 个文件，与"仓库里没有可运行 e2e"的说明矛盾。 |

### 7.3 失效链接清单（必须在 README 修复）

| 引用位置 | 失效引用 | 实际情况 |
|---|---|---|
| `README.md:24,197` | `docs/CODE_REVIEW.md` | **本次已修复**：本文即该路径。 |
| `README.md:198` | `docs/前端增强计划.md` | 文件不存在；内容已被 `前端对照文档.md` 取代，删除该行。 |
| `README.md:199` | `docs/项目对照与差异分析.md` | 文件不存在；对照内容散落在前端/后端对照文档，删除该行。 |
| `README.md:200` | `DEPLOYMENT.md`（仓库根） | 文件不存在；实际为 `docs/iOPSDesk DEPLOYMENT.md`。 |
| `docs/项目架构与代码评审总结.md:227,228,235` | 同上三个文件 | 归档文档中也应删除或划线。 |
| `docs/前端对照文档.md:7` | `docs/前端增强计划.md` | 删除该链接。 |
| `docs/MySQL模拟环境说明.md:188` | `DEPLOYMENT.md` | 改为 `docs/iOPSDesk DEPLOYMENT.md`。 |

### 7.4 删除建议汇总（完整可执行）

**直接删除**：

1. `web/test-results/` 整个目录（11 个遗留 E2E 产物）。
2. `web/src/views/Home.vue`（孤儿文件，无路由/import 引用）。
3. `docs/前端对照表.md`（若确认无需历史比对；本次已先加归档横幅，可直接删）。

**移入 `docs/archive/`（保留但不再作为当前文档）**：

4. `docs/项目架构与代码评审总结.md`
5. `docs/菜单权限控制逻辑设计.md`
6. `docs/MySQL模拟环境说明.md`
7. `docs/本地启动与测试指南.md`
8. `docs/后端对照表.md`（本次已加快照横幅）

**需要就地更新（不可删除）**：其余 7 份，见 §7.2。

### 7.5 本次已执行的标记

- 新建 `docs/CODE_REVIEW.md`（本文），补齐 README 中缺失的权威评审文档路径。
- 为 `docs/前端对照表.md` 增加**历史归档/已被取代**横幅。
- 为 `docs/后端对照表.md` 增加**时点快照**横幅并指向 `后端对照建议.md` §13 获取最新状态。
- 就地修复 `README.md` 的 4 个失效链接（现 9 个链接全部有效）、过时的单测计数、已被 LPAR 权限下沉推翻的"切换不影响权限"表述、HTTP 错误语义与 E2E 残留说明；文档索引改为"当前有效 / 历史归档"两层。

### 7.6 数字纠偏速查

| 项目 | 应改为 | 出现于 |
|---|---|---|
| 后端单测 | 16 → **20** | README、前端对照文档、后端对照建议 |
| i18n 字面量 key | 173/239/242 → **243** | 前端对照文档、实施核查、前端对照表 |
| 路由 | 20 → **21** | 前端对照文档 |
| `@PreAuthorize` | 42/46 → **38** | 后端对照表、后端对照建议、菜单权限设计、前端对照文档 |
| 迁移脚本 | C1–C11/B1 → **C1–C12（无 C3）+ B1/B2** | 全部旧文档 |
| 演示账号 | 5 → **≥9**（CNAOP、ORDERONLY、INV1、INV2 等） | README、本地启动指南 |

---

## 8. 优先整改路线图

### 第一批（P0，建议本迭代完成）

1. B-01/B-02 登录用户名规范化 + 原子失败计数。
2. B-08 路由守卫 LOGIN 级 fail-open（前端 1 行级别改动，收益高）。
3. F-01 空状态重置按钮、F-08 表单重复提交、F-10 刷新失败跳转。
4. B-12/B-13 分页上限与 inbox 过滤下推。
5. B-04 审计 IP 可信代理解析、B-06 Cookie Secure 默认值反转。
6. F-09 `v-html` 客户端二次清洗（DOMPurify）。

### 第二批（P1）

7. B-03 token 撤销机制、B-05 CSRF 前提固化。
8. B-14/B-15/B-24/B-25 错误语义（400/404/409 与 `@Valid`）。
9. B-16/B-26/B-27 并发与原子性（文案替换、迁移锁、授权 upsert）。
10. B-17 重复审计、B-18 双工厂分页、B-20 通知归属澄清。
11. F-06/F-07 前端竞态（in-flight 去重 + requestId）。
12. B-28～B-32 N+1 与无上限导出。

### 第三批（P2）

13. 文档处置（§7）：README 链接修正、两份对照表归档、状态增量补写、`web/test-results` 清理。
14. 死代码/死配置清理（B-34～B-41、F-13～F-32）。
15. 补齐 §6.2 列出的回归测试。

---

## 9. 附录：核实命令

```powershell
# 门禁（均通过）
cd api; mvn -B test
cd web; npm run check; npm test

# 计数
rg -n '^\s*@PreAuthorize' api/src/main/java | Measure-Object   # 38
rg -n '@Test' api/src/test/java | Measure-Object             # 20
Get-ChildItem api/src/main/resources/db/migration -Recurse -Filter *.sql  # 13

# 失效链接（应无输出）
rg -n 'CODE_REVIEW|前端增强计划|项目对照与差异分析|DEPLOYMENT\.md' README.md docs

# 残留 E2E 产物
Get-ChildItem web/test-results -Recurse -File
```

---

**文档状态**：当前有效（本文取代所有既有全面评审/对照类文档的"当前状态"表述）。后续代码变更后，请更新本文而不是继续在新的对照文档中重复记录。
