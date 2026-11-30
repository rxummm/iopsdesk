# iOpsDesk — 订单 / 库存 / AS400 运维管理 Demo

前后端分离的管理 Demo。**当前阶段用 MySQL 模拟 4 台 AS400 服务器**，可在无 IBM i 的环境下完整验收；
本地启动与门禁见 [`docs/本地启动与测试指南-2026-11-30.md`](docs/本地启动与测试指南-2026-11-30.md)；
后续切换到真实 IBM i 的步骤见 [`docs/AS400上线部署操作手册.md`](docs/AS400上线部署操作手册.md)。

## 目录结构

```
iOpsDesk/
├── api/                         # Spring Boot 3 后端
│   ├── src/main/java/com/iopsdesk/
│   │   ├── common/              # ApiResponse / ErrorCode / 异常处理 / 文案热加载
│   │   ├── config/              # 双 SqlSessionFactory、路由数据源、迁移、缓存、traceId、审计
│   │   └── module/              # order / inventory / monitor / auth / menu / notification / audit / admin / system
│   ├── src/main/resources/
│   │   ├── db/migration/common/ # C1__control.sql 等（含 C7__notification.sql）控制面（iopsdeskdb）
│   │   ├── db/migration/business/# B1__business.sql    业务面（4 个服务器库各一份）
│   │   ├── mapper/              # 仅复杂查询 XML
│   │   └── fonts/               # PDF 中文字体
│   └── deploy/                  # IBM i 部署脚本
├── web/                         # Vue 3 + Vite + Element Plus 前端
└── docs/                        # 7 份当前有效文档 + archive/ 历史归档
    ├── 本地启动与测试指南-2026-11-30.md
    ├── 代码评审与上线缺口分析-2026-11-30.md
    ├── 上线就绪结论与行动清单-2026-11-30.md
    ├── 上线环境侧工作手册-2026-11-30.md
    ├── AS400上线部署操作手册.md
    ├── iOPSDesk-DEPLOYMENT.md    # IHS / Service Commander 配置参考
    ├── 菜单权限与申请审批体系设计.md
    ├── Mapper与SQL方言-MySQL与AS400对照替换指南-2026-11-30.md
    ├── 路线B控制库迁移实施方案-2026-11-30.md
    ├── AS400实机测试记录-2026-11-30.md
    ├── 正式环境配置模板-2026-11-30.md
    └── archive/                 # 9 份历史文档，见 archive/README.md
```

## 技术选型

| 领域 | 选型 |
|---|---|
| 后端 | Java 17 + Spring Boot 3.3.5 + Maven，无 JPA/Hibernate |
| 持久层 | MyBatis-Plus 3.5.7：`BaseMapper` 单表 CRUD + XML 复杂查询 |
| 当前数据库 | MySQL 8（`root`/`root`），`iopsdeskdb` 控制库 + 4 个业务库模拟 4 台 AS400 |
| 目标数据库 | Db2 for i / JTOpen `jdbc:as400://`，`jt400:21.0.4:native-java11` |
| 分页 / 乐观锁 / 审计 | `PaginationInnerInterceptor`（按模式切 MYSQL/DB2）、`@Version`、`MetaObjectHandler` |
| 导出导入 | FastExcel 1.3.0 + Apache PDFBox 3（字体 classpath 读取） |
| 认证 | jjwt 0.12.x 双 token（30 分钟 / 7 天）+ httpOnly Cookie + 多密钥 kid 轮换 |
| 安全 | jsoup 白名单 sanitize、LOGIN_ATTEMPT 防暴破、Caffeine 缓存主动失效 |
| 前端 | Vue 3 + Vite + Router + Pinia + axios + Element Plus 按需自动导入 + wangEditor 5 |

## 本地启动

前置：MySQL 8 运行中，用户 `root`/`root`（可在 `application.yml` 用 `MYSQL_USERNAME/MYSQL_PASSWORD` 覆盖）。

```powershell
$env:JWT_KEYS = 'k1=b64:' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes('local-dev-secret-32-bytes-minimum!'))
$env:JWT_ACTIVE_KID = 'k1'
cd api; mvn spring-boot:run
cd web; npm install; npm run dev
```

- 后端 `http://localhost:8880`，健康检查 `/actuator/health`
- 前端 `http://localhost:5173`，`/api` 代理到后端
- 首次启动自动建库、建表并灌入演示数据

### 演示账号（密码均为 `123456`）

| 用户 | 组 | 效果 |
|---|---|---|
| `ITADMIN` | GRPIT | 个人超管，5+ 菜单全部可访问，显示“超级管理员” |
| `SALES1` | GRPSALES | 可访问 GRPSALES 授权的 GROUP 菜单 |
| `FIN1` | GRPFIN | 可访问 GRPFIN 授权的 GROUP 菜单 |
| `MULTI1` | GRPSALES+GRPFIN | 两个组授权的菜单可访问，其余红色“需授权” |
| `USER1` | GRPUSER | 普通登录用户 |

## 菜单结构

```
首页 / 使用帮助 / 关于                (PUBLIC，未登录可见)
业务管理                              (LOGIN，目录)
├── 订单管理                          (LOGIN)
└── 库存管理                          (LOGIN，目录)
    ├── 库存查询                      (LOGIN)
    └── 库位管理                      (LOGIN)
AS400运维                             (GROUP，目录)
├── 作业监控 / 性能监控 / 消息队列 / 系统状态   (GROUP，按组授权)
系统管理                              (GROUP，超管/GRPIT/GRPSALES)
```

未登录只返回 3 个 PUBLIC 菜单；GROUP 菜单组命中才 `canAccess=true`，否则红色“需授权”，点击不跳转。

## 四台 AS400 服务器切换

默认 `US400CND`。右上角下拉框选择 `US400CNA / US400CND / US400HK / US400HKD` 后：

- 后端写 httpOnly Cookie `AS400_SERVER`，`ServerRoutingFilter` + `ServerContextHolder` + `RoutingDataSource` 让**所有业务查询/操作**（订单、库存、监控）都走选中服务器的数据源；
- 菜单、权限、审批、通知已下沉到各 LPAR 业务库，切换 LPAR 后整套刷新（见 `B2__lpar_menu_difference.sql`）；审计仍集中在控制库但每行带 `SERVER` 列（见 `C12__audit_server.sql`）；错误码、登录尝试等始终在 `iopsdeskdb`；
- 当前页面通过 `as400-server-changed` 事件自动重新加载数据；
- 演示数据用 `DATABASE()` 写入库名，切换后可直观看到差异。

## 通知中心

- 表 `NOTIFICATION` **按用户隔离**：每条记录必带 `USERNAME`，查询与更新都只作用于当前登录用户；`C7__notification.sql` 为每个演示账号灌 2 条。
- 接口均要求已登录，用户名取自 JWT，不接受前端传入身份：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/notifications?page=1&size=20` | 当前用户通知分页，`size` 上限 100 |
| GET | `/api/v1/notifications/unread-count` | 当前用户未读数 |
| POST | `/api/v1/notifications/{id}/read` | 单条已读；非本人通知返回 `false`（SQL 带 `USERNAME`，受影响行数为 0） |
| POST | `/api/v1/notifications/read-all` | 全部已读，返回本次更新行数；重复调用返回 0，天然幂等 |

- 已读状态存库，刷新/重新登录后保持；顶栏登录后只拉未读数，展开弹层时才拉列表。
- HTTP 层默认要求登录（仅登录/刷新/菜单/`servers/options` 等白名单放行），接口再叠加方法级 `@PreAuthorize("@access.canUse(...)")`；错误按类型返回 400/401/404/409，前端按 `code != 0` 处理。
- 控制面 MyBatis 工厂必须保留 `MybatisPlusInterceptor`，否则 `selectPage` 不生效、`total` 恒为 0（本轮已修，见 `MybatisFactoryConfig`）。

## 前端列表页壳 DataTable

`web/src/components/DataTable.vue` 收口了「卡片头 + 列设置 + 工具栏 + 表格 + 分页 + 空状态」。订单、库存、库位、菜单、权限（2 张表）、路由共 **7 张表**已接入；新列表页不要再手拼这套结构。

```vue
<DataTable
  :title="t('pages.orders')"
  :data="rows" :loading="loading" :total="total"
  v-model:page="page" v-model:size="size"
  v-model:visible-columns="visibleColumns"
  :columns="columnOptions" :has-filters="hasFilters"
  @reset-columns="resetColumns" @reset-search="resetSearch"
  @change="onPageChange" @size-change="onSizeChange">
  <template #actions><el-button type="primary" @click="openCreate()">新建</el-button></template>
  <template #toolbar><QueryBar ... /></template>
  <el-table-column v-if="isColumnVisible('customerName')" prop="customerName" :label="t('orders.customerName')" />
</DataTable>
```

| 约定 | 说明 |
|---|---|
| `total=null` | 不分页（一次性列表）；数字则渲染 `AppPagination` |
| `fit`（默认 `true`） | 按视口计算表格 `max-height`，长列表内部滚动、分页不被挤出屏幕 |
| `has-filters` / `emptyReason` | 空状态区分无数据、筛选无结果、无权限；筛选无结果时给「重置」按钮，`reset-search` 事件接 `resetSearch` |
| `columns` + `v-model:visible-columns` | 接 `TableColumnSettings`；每列仍用 `v-if="isColumnVisible('key')"` 控制，storage key 为 `iopsdesk-columns-<tableKey>` |
| `skeleton` | 首次加载用 `RxSkeleton` 代替表格（目前菜单页启用） |
| 插槽 | `actions`、`toolbar`、默认列、`empty`；事件还有 `selection-change` |

分页/筛选/URL 同步用 `useTablePage`（`syncQuery: true` 时把 `page/size/筛选` 写进 query string），列表页不再各自维护 loading 与重置逻辑。

## 主要 API

统一响应 `{code,message,data}`，成功 `code=0`。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/menus` | 匿名可访问，未登录只返回 PUBLIC |
| POST | `/api/v1/auth/login|refresh|logout` | 模拟/真实 AS400 登录与双 token |
| GET | `/api/v1/servers` · POST `/api/v1/servers/switch` | 服务器列表与切换 |
| GET/POST/PUT/DELETE | `/api/v1/orders` | 订单 CRUD + 分页 + 乐观锁 |
| GET | `/api/v1/orders/stats` · `/export/excel` · `/export/pdf` | 聚合、导出 |
| POST | `/api/v1/orders/import/excel` | 整批事务 + 错误行号 |
| GET/POST/PUT/DELETE | `/api/v1/inventory` | 库存查询/维护 |
| GET/POST/PUT/DELETE | `/api/v1/inventory/locations` | 库位管理 |
| GET | `/api/v1/monitor/jobs|performance|messages|system` | AS400 运维监控（当前模拟） |
| GET | `/api/v1/notifications` · `/unread-count` | 当前用户通知分页 / 未读数 |
| POST | `/api/v1/notifications/{id}/read` · `/read-all` | 单条已读 / 全部已读（幂等） |
| POST | `/api/v1/admin/permissions/reload` · `/error-codes/reload` | 缓存/文案热加载 |
| GET | `/actuator/health` | 健康检查 |

## CORS：本地通配与生产覆盖

`application.yml` 默认只放行本机任意端口，方便 Vite 在 5173 被占用时自动 +1，也方便用 127.0.0.1/localhost 混用调试：

```yaml
app:
  cors:
    allowed-origins: ${CORS_ALLOWED_ORIGINS:http://localhost:[*],http://127.0.0.1:[*]}
```

- 这里用的是 Spring 的 **origin pattern**（`[*]` 匹配任意端口），不是普通 `*`；因为 `allowCredentials=true`（JWT 走 httpOnly Cookie），不能把 `Access-Control-Allow-Origin` 设成裸 `*`。
- **生产必须显式覆盖**，逗号分隔、只写 scheme + host + port，不要带路径或末尾斜杠：

```bash
export CORS_ALLOWED_ORIGINS='https://iopsdesk.example.com,https://iopsdesk-backup.example.com'
export COOKIE_SECURE=true   # HTTPS 下必须
```

- 需要子域时可用 pattern，如 `https://*.example.com`；不要为了省事保留 localhost 默认值上生产。
- 浏览器登录 403 但 `curl` 正常，先对比请求 `Origin` 的端口是否在白名单：预检/登录响应缺少 `Access-Control-Allow-Origin` 时浏览器会直接报 CORS，而不是后端登录失败。

## 构建与自测

```bash
cd api && mvn test                       # 20 个单测：权限评估 / JWT / 菜单规则 / 通知 / PDF 字体 / sanitize
cd api && mvn -B -DskipTests package     # target/iopsdesk-api-0.0.1-SNAPSHOT.jar
cd web && npm run check                  # 门禁：i18n key 全量校验 + 菜单/路由契约
cd web && npm test                       # Vitest：4 个 composable，15 个用例
cd web && npm run build                  # web/dist
```

`npm run check` 不是可选的格式检查：`check-i18n.mjs` 会扫描 `src/**/*.{vue,js}` 里所有字面量 `t('…')` 并比对 zh/en，缺 key 直接非 0 退出；`check-routes.mjs` 校验 `RouteManage` 的 `menuKey` 与 router 名称一致。

Playwright/E2E 已整体移除（依赖、配置、`e2e/`、脚本），仓库里没有可运行的 e2e，不要再按旧文档去找；当前回归靠上述门禁 + Vitest + 后端单测。（`web/test-results/` 仍有 11 个旧 E2E 产物，待清理。）

## 文档

**当前有效（11 份）**：

- [`docs/本地启动与测试指南-2026-11-30.md`](docs/本地启动与测试指南-2026-11-30.md)：本地启动、环境变量、门禁命令与功能冒烟。
- [`docs/代码评审与上线缺口分析-2026-11-30.md`](docs/代码评审与上线缺口分析-2026-11-30.md)：当前代码基线的唯一评审入口（N-01～N-15 + 修复记录 + 附录 A 历史基线）。
- [`docs/上线就绪结论与行动清单-2026-11-30.md`](docs/上线就绪结论与行动清单-2026-11-30.md)：Go/No-Go 判定、P0/P1/P2 行动项与验收勾选项。
- [`docs/上线环境侧工作手册-2026-11-30.md`](docs/上线环境侧工作手册-2026-11-30.md)：DBA/运维待执行工作、建表灌数据参考 SQL、回滚与故障速查。
- [`docs/AS400上线部署操作手册.md`](docs/AS400上线部署操作手册.md)：IBM i 上线 Runbook（步骤顺序与验收）。
- [`docs/iOPSDesk-DEPLOYMENT.md`](docs/iOPSDesk-DEPLOYMENT.md)：IFS / Service Commander / IHS ProxyPass 配置参考。
- [`docs/菜单权限与申请审批体系设计.md`](docs/菜单权限与申请审批体系设计.md)：权限与审批体系设计（已实现，含遗留风险）。
- [`docs/Mapper与SQL方言-MySQL与AS400对照替换指南-2026-11-30.md`](docs/Mapper与SQL方言-MySQL与AS400对照替换指南-2026-11-30.md)：MySQL/AS400 SQL 逐条对照、现成 AS400 mapper 与上线替换步骤。
- [`docs/路线B控制库迁移实施方案-2026-11-30.md`](docs/路线B控制库迁移实施方案-2026-11-30.md)：上线前继续用 MySQL、切换时 `CONTROL_DB_TYPE=db2` 把控制库迁到 AS400 的双模步骤与数据搬迁 SQL。
- [`docs/AS400实机测试记录-2026-11-30.md`](docs/AS400实机测试记录-2026-11-30.md)：PUB400 实机建表、冒烟结果、发现并修复的 Db2 方言问题。
- [`docs/正式环境配置模板-2026-11-30.md`](docs/正式环境配置模板-2026-11-30.md)：生产配置分层、环境变量清单、HTTPS/IHS 与单实例约束说明，配套 `api/deploy/templates/`。

**历史归档**：9 份已移入 [`docs/archive/`](docs/archive/README.md)，每份顶部有归档横幅并注明取代它的当前文档；另有 6 份完全失效文档已删除（清单见该 README）。请勿把归档件当作当前状态依据。
