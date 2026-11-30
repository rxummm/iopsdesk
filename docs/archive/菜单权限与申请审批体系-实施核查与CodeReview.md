> **已归档（2026-11-30）**：本文已被取代，仅作历史追溯，请勿作为当前状态依据。当前状态以 [docs/菜单权限与申请审批体系设计.md §0.1](../菜单权限与申请审批体系设计.md §0.1) 为准；索引见 [archive/README.md](README.md)。

# 菜单权限与申请审批体系 — 实施核查与 Code Review

> 核查日期：2026-11-29
> 范围：`docs/菜单权限与申请审批体系设计.md` 的全部设计目标、`api/` 与 `web/` 实现、迁移脚本、本地数据库状态，以及随后两轮复查提出的全部问题
> 结论：**设计已端到端落地；两轮复查提出的 22 项问题（17 + 5）全部修复；最终 Code Review 与四条验证命令全部通过。**
> 第三轮（2026-11-29，对照最新代码）：本文 24 条声明逐条复核**全部属实**，四道门禁实测全绿；另发现 1 项菜单类型校验缺口与若干优化项，见 §10。
> 第四轮（2026-11-29，收尾）：§10.3 的 9 项遗留全部落地并实测通过（C11 CHECK 约束、迁移 checksum、兜底审批人越位拦截、异常文案透出等），见 §11。**本文与当前代码已无差异。**

---

## 1. 结论摘要

| 阶段 | 结论 |
|---|---|
| 核查开始时 | 设计文档完整，但代码只有「实体 + Mapper + 服务」骨架：没有 Controller，接口鉴权仍走旧的 `@groupChecker`（含 `GRPIT` 后门），C8/C9 从未执行，新体系是死代码。 |
| 第一轮实现后 | 接入菜单下发、接口鉴权、申请审批、管理接口与前端页面；C8/C9 在本地库执行，20 个测试与 `npm run build` 通过。 |
| 第一轮复查 | 17 项问题：13 项属实、2 项部分属实、1 项与本机事实不符但流程风险成立、1 项为潜在风险。 |
| 第二轮复查 | 文档 24 条声明中 19 条属实；5 条不符（1 条键名假修复、1 条门禁漏检、1 条安全夸大、1 条虚构扩展点、1 条偏乐观）。 |
| 本轮修复后 | 全部问题已修复；新增 C10 幂等迁移、安全兜底、审批并发保护、菜单结构校验、性能索引与 i18n 收口；`mvn clean test` / `npm run check` / `npm run build` / 启动冒烟全部通过。 |

一个最直接的证据：核查时本地库 `SCHEMA_VERSION` 只到 `C7`；现在为 `B1, C1…C11`，`MENU_PERMISSION` 有 `ZONE/OWNER_GROUP`，`ACCESS_GRANT/ACCESS_REQUEST/ACCESS_APPROVER` 三张表齐全，`PENDING_KEY`、`(STATUS, EXPIRE_AT)` 索引与 8 条 CHECK 约束存在，`SCHEMA_CHECKSUM` 记录每个脚本的内容校验和。

---

## 2. 核查与修复方法

1. 阅读设计文档、实施总结、权限控制逻辑设计，全量扫描新旧权限类引用。
2. 逐项复核两轮复查清单，对每条结论给出「属实/部分属实/与事实不符」判定，再落到代码修改。
3. 检查 `C1…C11` 迁移脚本与 MySQL 实际 schema / `SCHEMA_VERSION` / `SCHEMA_CHECKSUM`。
4. 四道门禁：`mvn -q -DskipTests compile`、`mvn clean test`、`npm run check`、`npm run build`。
5. 启动应用执行迁移并做接口冒烟（见 §7）。
6. 修复完成后再做一次全量 Code Review 扫描（残留旧字段、旧接口、裸接口、切分/事务缺陷），见 §6。

---

## 3. 第一轮核查的原始问题与处置（历史记录）

### 3.1 P0

| # | 原始问题 | 处置 |
|---|---|---|
| P0-1 | 新权限体系完全未接入 HTTP 层 | 新增 `AccessController`（`/api/v1/access/*`）与 `AdminAccessController`（`/api/v1/admin/access/*`），菜单下发统一走 `AccessEvaluator` |
| P0-2 | 接口鉴权仍用旧 `@groupChecker` + `GRPIT` 后门 | 全部改为 `@access.canUse()`；删除 `GroupChecker`/`SuperAdminChecker`/`DemoMenuGrantService` |
| P0-3 | C9 删除的列/表仍被运行代码使用 | 实体、服务、巡检、管理页全部迁移到新字段/新表 |
| P0-4 | C8/C9 从未执行 | 修复种子数据后随应用启动执行 |
| P0-5 | C8 种子违反「运维区授权只能 ADMIN」 | OPS 授权统一 `SOURCE=ADMIN`，删除 GRPFIN→MONITOR_MSG |
| P0-6 | 申请单唯一键无法保留历史 | 改为生成列 `PENDING_KEY`，唯一键只约束 PENDING |
| P0-7 | 审批缺少「审批人 level=2」校验 | 增加 level 校验；写授权改为查后 UPDATE，支持封禁后重获批 |
| P0-8 | 求值缓存未注册、授权变更不失效 | 注册 `effectiveAccess`；所有授权变更经 `AccessGrantService` 并 `evictAll()` |
| P0-9 | 前端无法构建（i18n JSON 语法错误） | 修复 JSON，构建通过（键名问题见 §5.1） |

### 3.2 P1 / P2

| # | 原始问题 | 处置 |
|---|---|---|
| P1-1 | `module/menu` 与 `module/access` 重复实体/Mapper | 删除重复副本 |
| P1-2 | 申请页路由 `menuKey` 错写 `ORDER` | 改为 `ACCESS`，C8 增菜单与 EVERYONE 授权，本轮补齐 i18n 键 |
| P1-3 | 批准/拒绝 note 放 query | 改为 `@RequestBody DecisionDTO` |
| P1-4 | 提交未用有效 level 判定封禁/已可用 | 改用 `AccessEvaluator.evaluate` |
| P1-5 | 没有审批人/授权维护界面 | `AccessManage.vue` 补齐两个管理页签 |
| P1-6 | `AccessGrantService` 不存在（总结虚构） | 新增该服务，统一校验/审计/缓存失效 |
| P1-7 | 旧管理页仍提交旧字段 | 表单改为 `zone/ownerGroup` |
| P2-1 | 巡检仍对比 `ALLOWED_GROUPS` | 按 §8.3 重写并本轮补强（见 §4.14） |
| P2-2 | `isAdmin` 未校验 SOURCE | 增加 SOURCE 断言；通配仅 USER+ADMIN |
| P2-3 | EVERYONE 通配语义澄清 | 与设计的「通配在 SUBJECT_ID」一致，不改动 |
| P2-4 | 新模块零单测 | 新增 7 条 `AccessEvaluatorTest`，共 20 条 |
| P2-5 | 审计只记新值 | detail 记录 `old=... new=...` |

---

## 4. 第一轮复查 17 项：逐项修复记录

| # | 复查问题 | 判定 | 修复内容 | 状态 |
|---|---|---|---|---|
| P0-1 | 菜单管理可制造「下次启动失败」 | 部分属实 | `updateMenu` 增加**子树 ZONE 一致性**校验（BFS + 访问集合防环）；`syncRoutes` 调用 `validateZone` 并按 zone 自动挂 `ROOT_*`；OPS 巡检降级为告警 | ✅ |
| P0-2 | 「新增根菜单」按钮与后端约束矛盾 | 属实 | 工具栏按钮改为「新建菜单」，默认 `parentKey=ROOT_WORK`，表单增加 `parentKey` 必填；根仍不可新增 | ✅ |
| P0-3 | `npm run check` 失败 14 项 | 属实 | 组件改用已存在的复数 `notifications.*`；补 `menu.ACCESS`、`pages.access` 四种语言键 | ✅ |
| P0-4 | 改过的 C8 对已跑过旧 C8 的库不生效 | 本机事实不符 / 流程风险属实 | 新增 `C10__access_fix.sql`，幂等补 `PENDING_KEY`、唯一键、`ACCESS` 菜单与 EVERYONE 授权、`IDX_GRANT_STATUS_EXPIRE`；**C8/C9 保持不动** | ✅ |
| P0-5 | 审批是无保护的「先读后写」 | 属实 | `approve/reject/cancel` 改为带 `STATUS='PENDING'` 的 `UpdateWrapper` 条件更新，影响 0 行抛「申请单已被处理」；`GlobalExceptionHandler` 新增 `DuplicateKeyException` 友好提示（第四轮把状态码修正为 HTTP 409，见 §11.2 #3） | ✅ |
| P1-6 | `upsert` 不校验 CAP/主体组合 | 属实 | 写入层断言：`USER∈{USE,VIEW,NONE}`、`GROUP∈{USE,VIEW}`、`EVERYONE∈{VIEW}` 且主体必须为 `*`；未知 CAP 返回 400；OPS 拒绝 EVERYONE | ✅ |
| P1-7 | 两套管理入口并存 | 属实 | 删除 `AdminController` 的 `/user-grants`、`/super-admins` 及对应 Service/DTO/前端 API；`PermissionManage.vue` 改为基于 `/admin/access/grants` 的**只读授权总览**；`AdminAccessController` 成为唯一写入口 | ✅ |
| P1-8 | `accessLevel` 双轨元数据未退干净 | 属实 | 删除 `MenuVO.accessLevel` 及其下发；前端 store、`RecursiveMenu`、`UserProfileDialog` 改用 `zone/level`；`RouteManage` 按 `meta.zone` 正确映射 OPS；删除 `ACCESS_LEVEL` 字典、`ACCESS_LEVEL_TAG_MAP` 与相关 i18n 键 | ✅ |
| P1-9 | `level=1` 点击只弹警告 | 属实 | `RecursiveMenu.handleClick` 跳转 `/access?menuKey=...`；`AccessManage` 在挂载时读取 query 并打开预填申请弹窗 | ✅ |
| P1-10 | 管理 Tab 对所有人可见 | 属实 | 按 `menuStore.superAdmin` 或 `SYSTEM` 菜单 `level===2` 用 `v-if` 隐藏；6 个请求改为按 Tab 懒加载 | ✅ |
| P1-11 | `AccessManage` 全页硬编码中文 | 属实 | 全页改为 `t()`，两个语言包补齐 40+ 个新键；`npm run check` 覆盖全部字面量 key | ✅ |
| P1-12 | 菜单树 `level=0` 分支死代码 | 属实 | 删除该 Tag 分支 | ✅ |
| P1-13 | 求值全表扫描 + N+1 | 属实 | `activeGrants` 把到期条件下推 SQL 并加 `(STATUS,EXPIRE_AT)` 索引；`isAdmin` 改为定向 SQL；`AccessApproverService` 复用菜单缓存并提供批量 `scopesOf`/`menusWithPrimaryApprover`；`inbox` 加 `page/size` 分页并批量预加载 | ✅ |
| P2-14 | 安全完全依赖方法注解、巡检覆盖窄 | 属实 | `SecurityConfig` 改为 `authenticated()` 兜底 + 白名单 + JSON 401 entry point；巡检新增「`@access.` 表达式必须能解析出合法 `canUse` 键」与「裸注解接口告警」 | ✅ |
| P2-15 | OPS 巡检把历史数据当结构性错误 | 属实（部分是设计要求） | 降为 `log.error` 告警，排除 `REVOKED/EXPIRED`；真正的结构性错误仍拒绝启动 | ✅ |
| P2-16 | 到期清理任务未实现 | 属实（权限判定正确） | 管理页派生 `expired` 标识，到期行显示「已过期」标签；不引入 `@Scheduled`（求值层已按 `EXPIRE_AT` 过滤） | ✅ |
| P2-17 | 迁移脚本不可重跑、无事务 | 属实（潜在风险） | `DatabaseMigrationRunner` 每个脚本包 `TransactionTemplate`，失败打印脚本名/语句序号/语句预览；`splitStatements` 支持注释与引号，字符串内分号直接报错；写入「COMMENT 禁止分号」规则 | ✅ |

---

## 5. 第二轮复查 5 项：逐项修复记录

| # | 复查问题 | 修复内容 | 状态 |
|---|---|---|---|
| 1 | P0-9 修错键名：`notifications` vs `notification` | `LayoutHeaderActions.vue` 8 处 `t('notification.*')` 统一改为复数 `t('notifications.*')`，与两个语言包已有键对齐；通知铃铛不再显示原始 key | ✅ |
| 2 | §6 漏掉 `npm run check` 全红 | 补齐 `menu.ACCESS`/`pages.access`；本轮把 `npm run check` 列为正式门禁并写入 §7，当前 i18n 239 键 / 21 条路由全部通过 | ✅ |
| 3 | `ServerController` 两个裸接口，匿名可切服务器 | 第二轮先加 `@PreAuthorize("isAuthenticated()")` 止血；**第四轮收紧为 `@access.canUse('SYSTEM')`**（`AS400_OPS` 是目录键，巡检只允许引用 `MENU` 叶子键），并随 `ServerVO.canSwitch` 下发到前端禁用下拉框 | ✅ |
| 4 | §7.3「`ACCESS_REQUEST` 预留 STEP 扩展点」虚构 | 从本文档删除该说法；实体注释同步改为「生成列 PENDING_KEY 唯一约束」的准确描述 | ✅ |
| 5 | `upsert` 未拦 `GROUP+NONE`，静默无效 | 见 §4 P1-6；实测 `GROUP+NONE` 批量授权返回 1001，不再写库 | ✅ |

第二轮补充风险也一并处理：C8 事后追加 → C10；管理页制造 ZONE 违规 → §4 P0-1；审批竞态 → §4 P0-5；`superAdmins` 死缓存 → 从 `CacheConfig` 与 `AdminController.clearCaches()` 移除；双管理入口 → §4 P1-7。

---

## 6. 最终 Code Review（修复后全量扫描）

| 维度 | 结论 |
|---|---|
| 分层 | Controller 只接参/校验/调 Service/包 `ApiResponse`；事务与审计在 Service；保持项目原有分层与命名 |
| 授权写入 | 所有变更仍单点走 `AccessGrantService`（批量直授、个人直授、超管通配、撤销、按菜单撤销）；审批在 `AccessRequestService` 同事务写授权并清缓存 |
| 事务 | 菜单变更、授权、审批、`DatabaseMigrationRunner` 脚本级均有事务；MySQL DDL 隐式提交已在代码注释中说明「不承诺 DDL 原子回滚，只保证失败定位与版本标记不误写」 |
| 安全 | `/api/v1/**` 默认 `authenticated()`；白名单仅 `auth/login`、`auth/refresh`、`GET /menus`、`/error`（`GET /servers` 已移出白名单）；`ServerController#switchServer` 收紧为 `@access.canUse('SYSTEM')`；巡检覆盖 `@access.` 表达式解析 |
| 求值性能 | 到期过滤下推 SQL + 索引；管理员判定定向查询；审批人名单与菜单缓存复用；inbox 分页 + 批量预加载 |
| 缓存 | `effectiveAccess` 按用户 key 缓存，授权变更 `evictAll()`；实测授权/撤销后下一次请求立即生效 |
| 迁移 | C8/C9 未再改动；C10 幂等补丁对旧库/新库均安全；C11 追加 CHECK 约束；`DatabaseMigrationRunner` 有脚本级事务、`SCHEMA_CHECKSUM` 内容校验与 `BEGIN…END` 块感知切分 |
| 前端 | 路由 `meta.zone` 显式区分 PUBLIC/WORK/OPS；后端不再下发 `accessLevel`；管理页按权限隐藏 + 懒加载；全页 i18n |
| 本轮额外发现并修复 | ① 下线旧接口返回 500 → 新增 `NoResourceFoundException` handler，返回 404 信封；② SQL 侧 `EFFECTIVE_FROM <= NOW()` 在 DB/JVM 时钟有秒级偏差时可能让刚批准的授权短暂不可见 → 移除该 SQL 条件，仅下推到期条件，生效时间由 JVM 侧判断；③ 巡检对 `AuthController`/`MenuController`/`BasicErrorController` 等有意公开的控制器不再刷无效告警 |

> 路由 `meta.accessLevel` 仍保留为**前端静态守卫字段**（`PUBLIC/LOGIN/GROUP`），`check-routes.mjs` 也依赖它区分「哪些路由必须有 menuKey」。它不再由后端下发、也不参与任何菜单数据判定，因此不构成双轨元数据。

---

## 7. 验证结果

### 7.1 门禁命令

| 命令 | 结果 |
|---|---|
| `mvn -q -DskipTests compile` | ✅ BUILD SUCCESS（多次执行） |
| `mvn clean test` | ✅ BUILD SUCCESS，20 个测试全部通过（7+2+4+5+1+1） |
| `npm run check` | ✅ `i18n OK：239 个字面量 key 在两个语言包中均存在`；`路由契约 OK：21 条路由，21 个唯一 name` |
| `npm run build` | ✅ `built in ~5s`（仅有既存 chunk >500kB 警告） |

### 7.2 数据库与迁移

| 验证项 | 结果 |
|---|---|
| `SCHEMA_VERSION` | `B1, C1…C11`；C10 首次启动执行 19 条语句成功，C11 追加 8 条 CHECK 约束，重启按版本跳过 |
| `SCHEMA_CHECKSUM` | 每个已执行脚本一行规范化 SHA-256；脚本内容被改动时启动直接失败 |
| `ACCESS_REQUEST.PENDING_KEY` | `varchar(320)` STORED GENERATED + 唯一键 `UQ_REQ_PENDING` |
| `ACCESS_GRANT` 索引 | 新增 `IDX_GRANT_STATUS_EXPIRE (STATUS, EXPIRE_AT)` |
| `ACCESS` 菜单 | 存在（WORK / ROOT_WORK），`EVERYONE/*/ACCESS/USE` 基线授权存在 |
| 旧对象 | `ACCESS_LEVEL/ALLOWED_GROUPS/REQUIRE_USER_GRANT` 列、`SUPER_ADMIN`/`DEMO_USER_MENU` 表均已删除 |

### 7.3 运行时冒烟

应用以 `FAKE_MODE=true` 启动，`PermissionConsistencyChecker` 仅输出「GRPIT 只有 1 名审批人」运营性告警（符合设计 §8.3），未拒绝启动。

| 验证项 | 结果 |
|---|---|
| 匿名 `GET /api/v1/menus` | 200，只返回 PUBLIC 区 |
| 匿名 `POST /api/v1/servers/switch` | 401，body `{"code":1002,"message":"未登录或登录已过期，请重新登录"}` |
| 登录用户 `POST /servers/switch` | 无 `SYSTEM` 权限的普通用户返回 2003「无权限访问该功能」；`GET /servers` 同时返回 `canSwitch=false`，前端下拉框禁用 |
| `GET /access/menus`（INV1） | `ROOT_WORK/BUSINESS` level=1；`INVENTORY/INVENTORY_QUERY/LOCATION/ACCESS` level=2；运维区不出现 |
| `GET /access/catalog`（INV1） | 仅 WORK 菜单；运维菜单不出现 |
| INV1 访问 `/admin/access/grants` | 2003 拒绝 |
| 下线接口 `/admin/user-grants` | HTTP 404，`{"code":1001,"message":"接口不存在"}` |
| 重复提交同一 PENDING 申请 | 1001「已有一个待处理申请」 |
| 再次 approve 已批准申请 | 1001「申请单已处理」 |
| SALES1 收件箱（批量预加载） | 看到 PRIMARY 申请，`level=0`、`banned=false` |
| SALES1 批准 → 再次批准 | 首次 200；第二次 1001（条件更新生效） |
| `GROUP+NONE` 批量授权 | 1001，未写库 |
| `inbox?page=1&size=5` | 200，分页参数生效 |
| 授权/撤销后缓存 | 下一次 catalog/mine 请求立即反映新权限，无残留 |
| C10 重启 | 第二次启动日志显示「迁移 C10 已执行，跳过」，幂等性通过 |

---

## 8. 遗留风险与后续建议

1. **数据库层兜底已补齐（C11）**：`CK_GRANT_CAP`/`CK_GRANT_STATUS`/`CK_GRANT_SUBJECT_TYPE`/`CK_GRANT_EVERYONE_STAR`/`CK_GRANT_GROUP_NO_NONE`/`CK_GRANT_WILDCARD_USER_ONLY`/`CK_REQUEST_STATUS`/`CK_APPROVER_SCOPE_TYPE` 共 8 条 CHECK 约束已生效；存量数据（24 条授权、1 条申请、9 名审批人）校验通过。注意：唯一键冲突有专属 handler（HTTP 409），而 CHECK 违反抛 `DataIntegrityViolationException`，当前走兜底 handler 返回 500「系统繁忙」+ traceId——正常业务路径由服务层断言拦在前面，不会触发；只有绕过服务层直写库时才会看到，需按日志定位。
2. **生成列依赖 MySQL 8**：`PENDING_KEY` 使用 `GENERATED ALWAYS AS ... STORED`，切真实 DB2/AS400 时需改写。
3. **多级审批未实现**：设计 §12 明确不做，`ACCESS_REQUEST` 也没有 `STEP` 列；如将来要做需新增版本迁移，不能假设已有扩展点。
4. **IT 兜底占比监控**：设计 §5.2.1 的 P3 报告项未实现。
5. **`evict(username)` 仍是全清**：组授权批量变更会清空所有用户缓存；千行级可接受，后续可做组→成员反查精确失效。
6. **迁移 DDL 非原子**：MySQL DDL 隐式提交，脚本级事务只能在 DML 失败时回滚；C10 用「先判断再执行 + 只在全部成功后写版本」降低风险，仍建议上线前做备份演练。
7. **C9 不可回退**：回滚需重建旧列/表并反向迁移，准备独立反向脚本。
8. **路由 `meta.accessLevel`**：作为前端静态守卫与路由契约检查保留；后续若重构路由守卫，需同步修改 `scripts/check-routes.mjs` 的 `accessLevel` 解析。
9. **EVERYONE+USE 历史基线**：C8 种子中 `ACCESS` 菜单是 `EVERYONE+USE`；写入层现在只允许 `EVERYONE+VIEW`，历史行保留不冲突，新增全员授权请使用 VIEW。

---

## 9. 设计验收场景对照

| # | 场景 | 当前状态 |
|---|---|---|
| 1-6 | 组默认授权 / 组内差异化 / 跨组申请 / 100 人收回 10 人 / 封禁后重获批 | 支持（`AccessEvaluator` + 三值 CAP + `upsert` 组合校验） |
| 7 | 普通用户看不到也调不到运维菜单 | 支持（catalog 过滤 + submit 断言 + 写入断言 + DB CHECK 约束 + 巡检告警） |
| 8-9 | GRPIT 成员非管理员 / ITADMIN 通配 | 支持（`SOURCE=ADMIN` 断言） |
| 10-15 | 无组单授 / 同菜单不同组待遇 / 多组并集 / NONE 压过 VIEW / 冷却期 / 不能自批 | 支持 |
| 16-20 | IT 兜底 / 200 人只有 2 人能批 / 无审批人告警 / 自批落备份 / 归属组为空 | 支持（inbox primary/fallback 过滤 + `validateDecision` 兜底不越位 + 巡检告警） |

---

## 10. 第三轮复查（对照最新代码）

### 10.1 复核方式

- 不看文档注释，只看实现：逐条定位到类 / 方法 / 迁移脚本，再判定「属实 / 不符」；
- 重跑四道门禁；
- 只记录「与代码不符」或「代码存在但文档未覆盖」的问题。

| 门禁 | 实测结果 |
|---|---|
| `mvn -B test` | BUILD SUCCESS，`Tests run: 20, Failures: 0, Errors: 0`（AccessEvaluator 7 / JWT 2 / MenuPermission 4 / Notification 5 / PdfFont 1 / Jsoup 1） |
| `npm run check` | `i18n OK：239 个字面量 key 在两个语言包中均存在`；`路由契约 OK：21 条路由，21 个唯一 name` |
| `npm run build` | `✓ built in 4.84s`，仅既存 >500kB chunk 警告 |

### 10.2 声明核对（§4 / §5 / §6 的全部结论）

| 声明 | 结论 | 代码证据 |
|---|---|---|
| HTTP 层默认登录 + 白名单 + JSON 401 | 属实 | `SecurityConfig#securityFilterChain`：`anyRequest().authenticated()`；白名单仅 `POST auth/login`、`auth/refresh`、`GET menus`、`/error`（`GET servers` 已在第四轮移出）；401 输出 `ApiResponse.fail(1002)` |
| 方法级鉴权已启用 | 属实 | `MethodSecurityConfig` `@EnableMethodSecurity(prePostEnabled = true)`；`AccessChecker#canUse` 判定 `level >= 2` |
| 旧 `@groupChecker` 全部下线 | 属实 | 全库仅 `CacheConfig` 一处注释提及，无类与引用 |
| 授权写入单点走 `AccessGrantService` | 属实 | `batchGrant` / `grantDirect` / `grantAdminWildcard` / `revoke` / `revokeByMenu` 均 `isAdmin` 断言 + `evictAll()` + 审计 |
| `upsert` 组合校验 | 属实 | `USER∈{USE,VIEW,NONE}`、`GROUP∈{USE,VIEW}`、`EVERYONE∈{VIEW}` 且主体必须 `*`；`*` 仅 `USER+ADMIN`；OPS 拒 EVERYONE 且必须 `SOURCE=ADMIN` |
| `isAdmin` 只认 `SOURCE=ADMIN` 通配 | 属实 | `AccessEvaluator#isAdmin`：SQL 下推 `subjectType/subjectId/menuKey/source`，内存再断言一次 |
| `effectiveAccess` 缓存注册 + 变更失效 | 属实 | `CacheConfig` 注册 `menus` / `userGroups` / `effectiveAccess`；菜单变更时 `AdminServiceImpl` 同时清 `menus` 与 `effectiveAccess` |
| 到期条件下推、`EFFECTIVE_FROM` 留给 JVM | 属实 | `activeGrants()` `.apply("(EXPIRE_AT IS NULL OR EXPIRE_AT > NOW())")` + Java 侧判 `effectiveFrom`（与 §6 ③ 一致） |
| 审批并发保护 | 属实 | `approve/reject/cancel` 均 `UpdateWrapper.eq("STATUS","PENDING")`，`updated == 0` 抛「申请单已被处理」 |
| inbox 分页 + 批量预加载 + fallback 过滤 | 属实 | `inbox(page,size)` + `scopesOf` / `menusWithPrimaryApprover`；`FALLBACK` 且 `withPrimary.contains(key)` 时跳过 |
| 菜单结构校验（根 / 父子 ZONE / BFS 防环） | 属实 | `AdminServiceImpl#validateZone`（`visited` 集合）；`PermissionConsistencyChecker` 拒非法根与父子 ZONE 不一致 |
| 注解键校验（必须存在且为 MENU 叶子） | 属实 | `PermissionConsistencyChecker`：`USE_KEY` 正则解析、`menuType != MENU` 拒绝启动、裸接口告警（排除 3 个公开控制器） |
| 迁移脚本事务 + 失败定位 + 引号感知切分 | 属实 | `DatabaseMigrationRunner`：脚本级 `TransactionTemplate`、`第 N 条语句执行失败` + 预览、字符串内分号直接报错 |
| 唯一键 / 生成列 / 索引 | 属实 | `C8`：`UQ_GRANT`、`UQ_REQ_PENDING`、`UQ_APPROVER`、`PENDING_KEY` 生成列；`C10` 幂等补丁；`C9` 删除 3 列 + 2 表 |
| `PENDING_KEY` 未映射到实体 | 属实 | `AccessRequest` 实体无该字段，插入值由 DB 生成列计算 |
| 后端不再下发 `accessLevel` | 属实 | `api` 全库 `accessLevel` 0 命中；`MenuVO` 仅 `zone/level` |
| 前端 level=1 跳申请页并预填 | 属实 | `RecursiveMenu#handleClick` → `/access?menuKey=`；`AccessManage#openPrefilledApply` 在 `onMounted` 读 query |
| 管理 Tab 按权限隐藏 + 按 Tab 懒加载 | 属实 | `canManage = menuStore.superAdmin \|\| SYSTEM level===2`；`loadedTabs` 初始仅 `tree` |
| i18n 复数键修复 | 属实 | 全库 `notification.`（单数）0 命中；`AccessManage` 全页 `t()` |
| 旧接口下线 | 属实 | `AdminController` 仅 8 个 Mapping，无 `/user-grants`、`/super-admins` |

### 10.3 新发现的问题（第四轮已全部落地，逐项证据见 §11.2）

| # | 级别 | 问题 | 位置 | 建议 |
|---|---|---|---|---|
| 1 | P2 | `submit()` 只校验 `ZONE=WORK`，**不校验 `MENU_TYPE=MENU`**。`/access/catalog` 过滤了 DIR，但直接 `POST /access/requests` 传 `ROOT_WORK` 仍能通过（其 `ZONE` 恰为 `WORK`）。后果：目录键上产生无效申请单；因审批人需对该键 `level>=2`，这类单子基本批不动，会长期挂在 PENDING | `AccessRequestService#submit` | zone 校验后加 `if (!"MENU".equalsIgnoreCase(definition.getMenuType())) throw BAD_REQUEST`，与 catalog 过滤条件对齐 |
| 2 | P2 | `upsert()` 对非 `*` 键只校验菜单存在，同样不校验 `MENU_TYPE`，管理页批量授权可把 `USE` 写到目录键（目录 level=2 但子项仍 0，不构成提权，但污染数据） | `AccessGrantService#upsert` | 抽 `assertLeafMenu(menuKey)` 与 #1 复用 |
| 3 | P2 | `DuplicateKeyException` handler 返回 **HTTP 200**，其他 handler 用 404/401/500，HTTP 语义不一致，只能靠 body 的 `code` 判断 | `GlobalExceptionHandler#handleDuplicateKey` | 改 `HttpStatus.CONFLICT`(409) 或 400，并确认前端拦截器仍按 `code` 处理 |
| 4 | P3 | `batchGrant` 的 `changed++` 在双重循环内无条件累加，重复授权 / 仅更新也计数，返回值与审计 detail 会夸大「变更数」 | `AccessGrantService#batchGrant` | 让 `upsert` 返回 `INSERT/UPDATE/UNCHANGED`，按实际统计 |
| 5 | P3 | `myRequests` 无分页（`inbox` 已分页），单用户历史申请多时全量返回 | `AccessRequestService#myRequests` | 加 `page/size`，与 inbox 对齐 |
| 6 | P3 | `compute()` 冷缓存时 `activeGrants()` 无主体条件下推，把整表 `ACTIVE` 授权拉进内存 | `AccessEvaluator#compute` | 按 `USER=本人` / `GROUP∈组列表` / `EVERYONE` 三类条件下推 SQL |
| 7 | P3 | `SecurityConfig` 白名单仍 `permitAll` 放行 `GET /api/v1/servers`，实际靠 `ServerController` 的 `@PreAuthorize` 拦截；注解一旦被误删即裸奔 | `SecurityConfig` / `ServerController` | 移出白名单改为 `authenticated()` |
| 8 | 迁移 | `activeGrants` 的 `NOW()`、`findOne`/`recentRejected` 的 `LIMIT 1` 是 MySQL 方言 | `AccessEvaluator` / `AccessRequestService` | Db2 for i 改 `CURRENT TIMESTAMP` 与 `FETCH FIRST 1 ROW ONLY`（已记入 `后端架构与AS400平台迁移部署指南.md` §4.2） |
| 9 | 遗留 | 数据库层 CHECK/触发器（§8.1 第四道防线）未加 | — | 新增 `C11__access_constraints.sql`，8 条 CHECK 约束 |

### 10.4 结论

- §4（17 项）、§5（5 项）、§6 的全部结论与最新代码**一致**，不存在「文档说修了、代码没改」的情况；四道门禁实测与 §7 记录吻合。
- 唯一功能性缺口是**菜单类型校验**（#1 / #2 同源，一处逻辑），属「数据卫生」而非提权：已确认 `ROOT_WORK` 等目录键没有任何 `USE` 授权，故不构成越权访问。
- 建议下一轮只做 #1 + #2（抽一个 `assertLeafMenu`，改动最小）+ #3（HTTP 语义），其余按需排期。

---

## 11. 第四轮复查与收尾（对照最新代码）

### 11.1 复核方式

- 以「代码为准」重扫 §10.3 的 9 项，逐项定位到方法/脚本，再在真实 MySQL 上启动、用 HTTP 实测行为；
- 本轮额外用 `curl.exe` + `--data-binary @文件` 发送请求体，绕开 PowerShell 5 对内嵌双引号的改写，避免把「测试脚本自身编码问题」误判成接口缺陷。

| 门禁 | 本轮实测结果 |
|---|---|
| `mvn -o -f api/pom.xml test` | ✅ `Tests run: 20, Failures: 0, Errors: 0`，BUILD SUCCESS |
| `npm run check` | ✅ `i18n OK：242 个字面量 key 在两个语言包中均存在`；`路由契约 OK：21 条路由，21 个唯一 name`（较第三轮的 239 键 +3：`access.menuKeysHint`、`access.dirNotGrantable`、`header.serverNoPermission`） |
| `npm run build` | ✅ `✓ built in 4.86s`，仅既存 >500kB chunk 警告 |
| 后端启动 | ✅ 8880 端口正常，`迁移 C1…C11 已执行，跳过`；巡检输出「菜单 20 个，授权 24 条」 |

### 11.2 §10.3 九项遗留逐项落地

| # | 落地方式 | 代码证据 |
|---|---|---|
| 1 | `submit()` 在 zone 校验后追加 `MENU_TYPE=MENU` 断言，与 `/access/catalog` 过滤条件对齐 | `AccessRequestService#submit`：`只能对具体菜单申请权限，目录节点不可申请` |
| 2 | 批量授权前一次性校验全部菜单键：不存在 → 400；非 `MENU`（目录）→ 400 | `AccessGrantService#validateMenuKeys`：`只能对 MENU 叶子菜单授权，目录节点不可授权: <KEY>`；前端 `AccessManage` 同步拦截并展示 `access.menuKeysHint` |
| 3 | `DuplicateKeyException` 改为 **HTTP 409**，保留统一信封 | `GlobalExceptionHandler#handleDuplicateKey`；前端 `request.js` 在非 2xx 分支优先取响应体 `code/message`，不再显示 axios 默认文案 |
| 4 | `upsert()` 返回 `INSERT / UPDATE / UNCHANGED`，`UNCHANGED` 不写库、不写审计；`batchGrant` 只统计真实变更 | `AccessGrantService#upsert` + `batchGrant` 中 `if (!UNCHANGED.equals(action))` |
| 5 | `myRequests` 增加 `page/size`（默认 1/200，上限 500），走分页插件 | `AccessRequestService#myRequests`；`AccessController#mine` 暴露同名参数 |
| 6 | 冷缓存时按主体三类条件下推 SQL（`EVERYONE` / 本人 `USER` / 所在 `GROUP`），不再整表拉取 | `AccessEvaluator#subjectScoped` + `activeGrants(wrapper)` |
| 7 | `GET /api/v1/servers` 移出 `permitAll` 白名单，交回 `authenticated()` + 方法注解 | `SecurityConfig` |
| 8 | 全部 `last("LIMIT 1")` 改为分页插件取首行，消除 MySQL 方言 | `AccessRequestService`（`findOne` / `recentRejected` 等） |
| 9 | 新增 `C11__access_constraints.sql`：8 条 CHECK 约束作为第四道防线 | 见 §11.4 数据库实测 |

本轮同时补齐三处「第三轮遗留但未单列」的实现细节：

- `PermissionConsistencyChecker` 的 `USE_KEY` 正则由 `[A-Z_]+` 改为 `[A-Z0-9_]+`，否则 `@access.canUse('AS400_OPS')` 这类带数字的菜单键会被误判为非法表达式并**拒绝启动**；
- `DatabaseMigrationRunner` 新增 `SCHEMA_CHECKSUM` 表（脚本内容被静默修改即拒绝启动）与 `BEGIN…END` 块深度识别（块内分号不再切分语句）；
- `ServerController#switchServer` 的注解改为 `@access.canUse('SYSTEM')`（`AS400_OPS` 是 `DIR` 目录键，巡检只允许引用 `MENU` 叶子键）；`ServerVO` 增加 `canSwitch`，前端 `server` store 与 `LayoutHeaderActions` 据此禁用下拉框并提示 `header.serverNoPermission`。

### 11.3 本轮新发现并修复（3 项）

| # | 级别 | 问题 | 修复 |
|---|---|---|---|
| 1 | P1 | `GlobalExceptionHandler#handleBusiness` 一律返回 `ERROR_CODE` 表里的默认文案，把 `submit`/`upsert` 里写明的具体原因（如「目录节点不可申请」「该菜单对您已封禁」）全部吞掉，用户只看到「参数错误，请检查输入」——等于让前两轮新增的所有细分校验在界面上失效 | 新增 `resolveMessage(ex)`：具体原因与默认文案不同时优先透出具体原因；`ERROR_CODE` 热改能力仅用于默认文案场景 |
| 2 | P1 | **兜底审批人越位**：`inbox` 用 `FALLBACK + withPrimary` 把「归属组有人能批」的申请从 IT 视线里过滤掉，但 `approve/reject` 只校验 `isApprover()`，IT 直接调接口仍可批单，绕开设计 §5.2.1「让 IT 兜底而不越位」 | `AccessApproverService#primaryApprovers` 返回归属组审批人名单；`AccessRequestService#validateDecision` 中 `FALLBACK` 审批人先剔除申请人本人（不能自批），若仍有其他 primary 则拒绝：「该申请应由归属组审批人处理，兜底审批人不越位」 |
| 3 | P3 | 非法 JSON 请求体走兜底 handler，返回 **HTTP 500「系统繁忙」**，把客户端错误伪装成服务端故障 | 新增 `HttpMessageNotReadableException` handler → HTTP 400 + 1001「参数错误，请检查输入」 |

### 11.4 运行时实测（真实 MySQL + FAKE_MODE）

| 验证项 | 实测结果 |
|---|---|
| `USER1` 提交目录键 `BUSINESS` | `1001`「只能对具体菜单申请权限，目录节点不可申请」 |
| `ITADMIN` 批量授权目录键 `ROOT_WORK` | `1001`「只能对 MENU 叶子菜单授权，目录节点不可授权: ROOT_WORK」，库内授权数仍为 24 |
| `USER1` 重复提交同一 PENDING 申请 | `1001`「您对该菜单已有一个待处理申请，请勿重复提交」 |
| `USER1` `GET /api/v1/servers` | `canSwitch=false` |
| `USER1` `POST /api/v1/servers/switch` | `2003`「无权限访问该功能，请联系管理员」 |
| `ITADMIN` `GET /api/v1/servers` | `canSwitch=true` |
| `USER1` 提交 `LOCATION` → 各角色收件箱 | IT 收件箱 **0 条**（fallback 被过滤）；`INV1` 收件箱 1 条且 `scope=PRIMARY` |
| `ITADMIN` 批准该申请 | `2003`「该申请应由归属组审批人处理，兜底审批人不越位」 |
| `INV1` 批准该申请 | `200`；`mine` 显示 `APPROVED` 且带 `grantId` |
| 再次批准同一申请 | `1001`「申请单已处理，无法重复审批」（条件更新生效） |
| 非法 JSON 请求体 | HTTP `400` + `1001`「参数错误，请检查输入」 |
| 测试数据清理 | 复查后库内恢复为授权 24 条、申请 1 条（`INV1/FIN_REPORT/APPROVED`）、审计 174 条、审批人 9 名，未留测试残留 |

> 说明：业务异常统一以 **HTTP 200 + 信封 `code`** 返回（仅 401/404/409/400 这几类协议级错误才改 HTTP 状态），故上表「结果」列写的是信封 `code`。另：`@PreAuthorize` 是方法调用前的 AOP 拦截，**晚于** Spring MVC 的参数绑定/校验，所以给 `/servers/switch` 传缺字段的 body 会先得到 1001「server 不能为空」，传合法 body 才会看到 2003「无权限访问该功能」——两者都是预期行为，不构成鉴权绕过（缺字段的请求同样无法切服务器）。

数据库侧：

| 验证项 | 结果 |
|---|---|
| `SCHEMA_CHECKSUM` | 11 行（`B1`、`C1`、`C2`、`C4`…`C11`；`C3` 为早期已删脚本，仅留在 `SCHEMA_VERSION` 中），`C11` 校验和 `072a9f62cb88…` |
| CHECK 约束 | `CK_GRANT_CAP`、`CK_GRANT_STATUS`、`CK_GRANT_SUBJECT_TYPE`、`CK_GRANT_EVERYONE_STAR`、`CK_GRANT_GROUP_NO_NONE`、`CK_GRANT_WILDCARD_USER_ONLY`、`CK_REQUEST_STATUS`、`CK_APPROVER_SCOPE_TYPE` 全部生效 |
| 存量数据 | 24 条授权 / 1 条申请 / 9 名审批人，均满足新增约束 |

### 11.5 结论

- §10.3 的 9 项遗留**全部落地并实测通过**，§10.4 提出的「下一轮只做 #1/#2/#3」已闭环，本轮另外堵上 2 个 P1 与 1 个 P3。
- 权限体系当前为**四道防线**：HTTP 默认认证 + 方法级 `@access.canUse` → 写入层组合断言 → 审批条件更新 → 数据库 CHECK 约束；启动巡检作为一致性告警补充。
- 本文档与代码的差异已全部消除；§7 / §8 / §10 中标注为「未实现/未加」的条目均已改为当前实现描述。

--
