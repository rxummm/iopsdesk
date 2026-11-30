> **已归档（2026-11-30）**：本文已被取代，仅作历史追溯，请勿作为当前状态依据。当前状态以 [docs/代码评审与上线缺口分析-2026-11-30.md 附录 A](../代码评审与上线缺口分析-2026-11-30.md 附录 A) 为准；索引见 [archive/README.md](README.md)。

# iOpsDesk 前后端契约与权限专项 Code Review

> **审查日期**：2026-11-29
> **审查范围**：`api/`（143 个 Java 文件）、`web/`（37 个 Vue 文件及全部 `.js` 源码）、相关迁移脚本与配置
> **审查方式**：静态通读核心链路（认证、权限求值、订单、库存、审批、菜单、路由守卫、请求封装），未修改代码，未执行构建/测试
> **结论**：**7 / 10**。架构底座与权限模型明显优于一般业务项目，但存在接口契约被静默忽略、读写权限共用 Key、刷新令牌外泄等上线前必须修复的问题。
> **文档定位**：本文是增量专项审查，不覆盖也不改写既有的 `docs/CODE_REVIEW.md` 与历史评审文档；修复完成后建议在两份文档中互相引用。

---

## 目录

- [1. 结论摘要](#1-结论摘要)
- [2. 问题总览](#2-问题总览)
- [3. 阻塞级 Critical](#3-阻塞级-critical)
- [4. 警告级 Major](#4-警告级-major)
- [5. 优化级 Minor](#5-优化级-minor)
- [6. 修复顺序与步骤](#6-修复顺序与步骤)
- [7. 验收清单与回归命令](#7-验收清单与回归命令)
- [8. 发布、回滚与迁移注意事项](#8-发布回滚与迁移注意事项)
- [9. 附录：审查证据](#9-附录审查证据)

---

## 1. 结论摘要

### 1.1 总体评价

项目在以下方面做得扎实：

- `SecurityConfig` 默认 `authenticated`，只显式放行登录、刷新、匿名菜单与 LPAR 选项，新增 Controller 漏注解不会直接裸奔；
- `AccessEvaluator` 的三值 CAP（USE / VIEW / NONE）、个人 DENY 优先、祖先传播模型清晰，缓存键带 LPAR 前缀，避免多服务器串味；
- 富文本统一走 `JsoupSanitizer` 白名单；Mapper 全部使用 `#{}`，未发现 SQL 注入；
- 主要写操作使用 `@Transactional(rollbackFor = Exception.class)`，审批/撤回使用条件更新防止并发重复处理；
- 前端 Axios 拦截器对 401 做了单例刷新、对非 2xx 信封做统一解包，错误处理闭环基本完整。

主要短板集中在三类：

1. **前后端契约漂移**：订单筛选参数后端完全没有接收、审批分页没有总数、工作台跨权限聚合；
2. **权限粒度错误**：库存读权限同时控制写操作、路由守卫对“菜单缺失”fail-open、OPS 来源校验只存在于写入层；
3. **令牌与缓存生命周期**：refreshToken 出现在响应体、登出不吊销、权限缓存事务提交前失效。

### 1.2 关键数字

| 项目 | 数值 |
|---|---|
| 审查的 Java 文件 | 143（含 6 个测试类） |
| 审查的 Vue 文件 | 37 |
| 发现阻塞级问题 | 4 |
| 发现警告级问题 | 16 |
| 发现优化级问题 | 15 |
| 未发现 SQL 注入 | Mapper XML 无 `${}` 拼接 |
| 未执行的门禁 | 审查阶段为静态审查；实施后的编译/测试/构建结果见第 10 章 |

### 1.3 建议发布结论

**当前代码不建议直接上线。** 完成第 6 章“批次 1 + 批次 2”后可进入预发；批次 3、4 可作为上线后的第一个迭代，但 `M-4`（导入长事务）、`M-5`（导出 OOM）、`M-6`（审批漏单）建议在生产放量前完成。

---

## 2. 问题总览

| ID | 级别 | 模块 | 问题一句话 | 主要影响 |
|---|---|---|---|---|
| C-1 | Critical | 订单 | 前端传 `customerName/status`，后端完全不接收 | 筛选无效、数据超范围展示 |
| C-2 | Critical | 库存 | 增删改复用 `INVENTORY_QUERY` 读权限 | 只读用户可改/删库存 |
| C-3 | Critical | 前端路由 | LOGIN 级路由在菜单缺失时放行 | 无权限页面可被直接访问 |
| C-4 | Critical | 认证 | 登录响应体返回 refreshToken | XSS 可窃取 7 天令牌 |
| M-1 | Major | 权限缓存 | 事务提交前清缓存 | 撤销权限后仍可访问最多 5 分钟 |
| M-2 | Major | 认证 | refreshToken 无吊销、刷新不校验账号状态 | 登出/停用后仍可续期 |
| M-3 | Major | 权限求值 | OPS 仅写入层限制 ADMIN 来源 | 脏数据可绕过运维区限制 |
| M-4 | Major | 订单导入 | 事务包住文件解析；`NOW()` 仅 MySQL | 长事务、切 DB2 后导入失败 |
| M-5 | Major | 订单导出 | 全表 `selectList` 进内存 | 大表导出 OOM |
| M-6 | Major | 审批 | 后端分页但响应无 total，前端无分页器 | 超过 200 条审批漏单 |
| M-7 | Major | 授权 | 批量授权逐行查库、逐行审计 | 批量操作慢、长事务 |
| M-8 | Major | 审批 | `expireDays` 可为空，生成永久授权 | 权限永久化 |
| M-9 | Major | 菜单 | 改菜单逐节点查子菜单、无环检测 | N+1、菜单树消失 |
| M-10 | Major | 分层 | Controller 写业务逻辑、管理接口返回 Entity | 契约不稳、逻辑难复用 |
| M-11 | Major | 工作台 | 聚合多个不同权限接口 | 普通用户每次进入报 403 |
| M-12 | Major | 服务器切换 | 服务端已切换、前端状态未切换 | 界面与数据源错位 |
| M-13 | Major | 订单编辑 | 乐观锁 `version` 可手工编辑 | 覆盖保护失效 |
| M-14 | Major | 前端工程 | 实际为 JS，未使用 TypeScript | 契约错误无法编译期发现 |
| M-15 | Major | 配置 | 默认 `root/root`、`fake-mode=true`、明文密码 | 误部署变演示认证 |
| M-16 | Major | 监控 | 监控查询无分页/上限 | 时序数据增长后拖垮响应 |
| m-1 | Minor | 菜单 | 匿名菜单未过滤 `enabled/visible` | 停用公共菜单仍显示 |
| m-2 | Minor | 库存 | `LIKE '%kw%'` 导致索引失效 | 大表查询慢 |
| m-3 | Minor | 可观测性 | TraceId / XFF 可被客户端伪造 | 日志与审计污染 |
| m-4 | Minor | 启动探针 | 主键回填探针可能残留脏数据 | 业务表出现探针订单 |
| m-5 | Minor | 授权 | 非法 `expireAt` 落成 500 | 客户端输入错误被报成服务故障 |
| m-6 | Minor | 导出 | 响应头先提交，异常无法回信封 | 客户端拿到 200 + 截断文件 |
| m-7 | Minor | XSS | 备注 `v-html` 仅依赖后端清洗 | 未来新增写入口可能绕过 |
| m-8 | Minor | 代码重复 | 权限页/路由页/表单/映射重复 | 维护成本高、易漂移 |
| m-9 | Minor | 样式 | `.app-main` 与页面容器重复 padding | 间距 32px、风格不一致 |
| m-10 | Minor | 主键 | `Long` 直出前端 | 切雪花 ID 后精度丢失 |
| m-11 | Minor | 事务 | 自调用 + 未写 `rollbackFor` | 规范隐患 |
| m-12 | Minor | 删除接口 | 删除不存在记录仍返回成功 | 前端误判成功 |
| m-13 | Minor | 管理员判定 | `/menus` 每次查库判管理员 | 重复查询 |
| m-14 | Minor | CSRF | 关闭 CSRF，仅靠 SameSite | 跨站策略变化后暴露 |
| m-15 | Minor | 错误码 | `new BusinessException(1002, ...)` 魔法值 | 错误码调整漏改 |

---

## 3. 阻塞级 Critical

### C-1 订单列表筛选条件被后端完全丢弃

**位置**

- `api/src/main/java/com/iopsdesk/module/order/controller/OrderController.java#page`
- `api/src/main/java/com/iopsdesk/module/order/service/impl/OrderServiceImpl.java#pageOrders`
- `web/src/views/Orders.vue`
- `web/src/composables/useTablePage.js`

**问题描述**

前端通过 `useTablePage` 明确发送 `customerName`、`status`，但后端 `page` 方法只声明了 `PageQuery`，两个筛选参数没有绑定；`pageOrders` 又使用 `orderMapper.selectPage(page, null)`，没有任何 `where`。结果是：

- 输入客户名、选择状态后，返回的仍是全量订单；
- 分页总数与筛选结果不一致；
- 不会抛错，联调时很容易被误判为“筛选只是没生效”，实际是契约断裂。

**修复建议**

新增专用查询对象，并下推到 SQL，同时固定排序保证分页稳定。

```java
// api/.../order/dto/OrderPageQuery.java
public record OrderPageQuery(
        @Min(1) Integer page,
        @Min(1) @Max(100) Integer size,
        @Size(max = 100) String customerName,
        @Size(max = 32) String status) {
    public int pageValue() { return page == null ? 1 : page; }
    public int sizeValue() { return size == null ? 10 : size; }
}
```

```java
@GetMapping
@PreAuthorize("@access.canUse('ORDER')")
public ApiResponse<PageResult<OrderVO>> page(@Valid OrderPageQuery query) {
    return ApiResponse.ok(orderService.pageOrders(query));
}
```

```java
LambdaQueryWrapper<Order> qw = new LambdaQueryWrapper<Order>()
        .like(StringUtils.hasText(query.customerName()), Order::getCustomerName, query.customerName())
        .eq(StringUtils.hasText(query.status()), Order::getStatus, query.status())
        // 没有 ORDER BY 时 MySQL 分页顺序不稳定，翻页可能重复/遗漏
        .orderByDesc(Order::getOrderId);
IPage<Order> result = orderMapper.selectPage(
        new Page<>(query.pageValue(), query.sizeValue()), qw);
```

前端不需要改参数名，继续保持 `customerName/status`；补一条集成测试锁定契约。

---

### C-2 库存“查询权限”同时控制新增、修改、删除

**位置**

- `api/src/main/java/com/iopsdesk/module/inventory/controller/InventoryController.java`

**问题描述**

`create / update / delete` 全部使用 `@access.canUse('INVENTORY_QUERY')`。`INVENTORY_QUERY` 是“库存查询”语义，通常授予只读岗位；当前实现下，任何能查库存的人都能改库存、删库存，属于权限粒度错误。

补充：`INVENTORY` 在 `C1__control.sql` 中是 `DIR`（目录），不能直接用于 `@PreAuthorize`；启动巡检 `PermissionConsistencyChecker` 会拒绝引用目录键。

**修复建议**

新增一个隐藏的 `INVENTORY_MANAGE` 叶子权限键，读接口改为 `canView`，写接口要求 `canUse('INVENTORY_MANAGE')`。

```java
@GetMapping
@PreAuthorize("@access.canView('INVENTORY_QUERY')")
public ApiResponse<PageResult<InventoryVO>> page(...) { ... }

@PostMapping
@PreAuthorize("@access.canUse('INVENTORY_MANAGE')")
public ApiResponse<InventoryVO> create(...) { ... }

@PutMapping("/{id}")
@PreAuthorize("@access.canUse('INVENTORY_MANAGE')")
public ApiResponse<InventoryVO> update(...) { ... }

@DeleteMapping("/{id}")
@PreAuthorize("@access.canUse('INVENTORY_MANAGE')")
public ApiResponse<Void> delete(...) { ... }
```

迁移脚本（当前 `MENU_PERMISSION` 已删除 `ACCESS_LEVEL/ALLOWED_GROUPS/REQUIRE_USER_GRANT`，不要照抄 C8）：

```sql
-- api/src/main/resources/db/migration/common/C15__inventory_manage_permission.sql
INSERT IGNORE INTO MENU_PERMISSION
(MENU_KEY, MENU_NAME, SORT_ORDER, PARENT_KEY, MENU_TYPE, ROUTE_NAME, ICON,
 ENABLED, VISIBLE, PATH, COMPONENT, ZONE, OWNER_GROUP)
VALUES
('INVENTORY_MANAGE', '库存维护', 23, 'INVENTORY', 'MENU', NULL, 'Edit',
 1, 0, NULL, NULL, 'WORK', 'GRPINV');

-- 保持现有演示行为：库存组仍有维护权；若希望收紧，删除这一行即可
INSERT IGNORE INTO ACCESS_GRANT (SUBJECT_TYPE, SUBJECT_ID, MENU_KEY, CAP, SOURCE, REASON)
VALUES ('GROUP', 'GRPINV', 'INVENTORY_MANAGE', 'USE', 'BASELINE', '库存组默认维护权限');
```

同时：

- 在 `MenuKeys` 增加 `INVENTORY_MANAGE` 并加入 `ALL`，否则启动巡检会拒绝；
- `VISIBLE=0` 不会出现在侧边栏，`MenuPermissionServiceImpl` 也不会下发它，因此前端拿不到该 Key 的 level。建议在 `/api/v1/menus` 响应中增加 `capabilities`（所有求值键 → level），供按钮级权限判断；或者先接受“按钮仍显示，点击后 403”，但体验较差。

**关于 `LOCATION` 的说明**

`C8` 给 `GRPINV` 的 `LOCATION` 是 `VIEW`，而 `LOCATION` 页面所有接口都要求 `canUse`。如果产品语义是“level=1 仅表示可见、可申请，不能进入页面”，当前实现是正确的；如果希望“只读查看库位”，则 GET 应改为 `canView('LOCATION')`。这是一个需要产品确认的语义问题，不计入本 Critical。

---

### C-3 前端登录态路由守卫存在“菜单缺失即放行”

**位置**

- `web/src/router/index.js#beforeEach` 的 `accessLevel === 'LOGIN'` 分支

**问题描述**

```js
const menu = menuStore.flatMenus.find((item) => item.menuKey === to.meta.menuKey)
if (menu && menu.canAccess === false) {
  ElMessage.warning(reasonText(menu.reason))
  return next(false)
}
return next()
```

当用户完全没有该菜单（后端不会下发）时，`menu` 为 `undefined`，条件不成立，直接放行。例如无 `ORDER` 权限的用户手动输入 `/orders`，页面会挂载并发起请求，最终只看到 403 提示和空表格。后端接口仍有 `@PreAuthorize` 兜底，所以不是数据泄漏，但属于明确的越权页面访问与错误提示。

**修复建议**

```js
const menu = menuStore.flatMenus.find((item) => item.menuKey === to.meta.menuKey)
if (!menu || menu.canAccess === false) {
  ElMessage.warning(menu ? reasonText(menu.reason) : i18n.global.t('common.noPermission'))
  return next(false)
}
return next()
```

对 `workbench` 这类“登录即可、无菜单键”的页面，显式不声明 `meta.menuKey`，或在守卫中白名单处理，避免用“菜单缺失”表达“无需菜单”。

---

### C-4 登录/刷新响应体把 refreshToken 返回给浏览器

**位置**

- `api/src/main/java/com/iopsdesk/module/auth/controller/AuthController.java#login/refresh`
- `api/src/main/java/com/iopsdesk/module/auth/dto/TokenVO.java`

**问题描述**

Token 已经写入 `HttpOnly + Secure + SameSite=Strict` Cookie，但接口又把 `accessToken` 和 `refreshToken` 放进 JSON 响应体。前端并未使用它们。一旦发生 XSS，攻击者可以直接读走 7 天有效的 refreshToken，`HttpOnly` 的保护完全失效。

**修复建议**

Cookie 模式下响应体只返回非敏感元数据。

```java
public record LoginResultVO(String username, long expiresIn) {}
```

```java
TokenVO token = authService.login(...);
CookieUtil.writeTokens(response, token.getAccessToken(), token.getRefreshToken(), cookieSecure);
return ApiResponse.ok(new LoginResultVO(dto.getUsername(), token.getExpiresIn()));
```

`/auth/refresh` 同理，只返回 `expiresIn`。如果未来确实要改用 Authorization Header，也只返回 accessToken，绝不返回 refreshToken。

---

## 4. 警告级 Major

### M-1 权限缓存在事务提交前被清空，可能缓存到旧权限

**位置**：`AccessGrantService#batchGrant/revoke`、`AccessRequestService#approve`、`AdminServiceImpl#createMenu/updateMenu/deleteMenu`

**问题描述**：这些方法都带 `@Transactional`，却在事务内部调用 `permissionCacheService.invalidate*()`。清空后、提交前，任何并发请求都会用未提交的旧数据重新填充 Caffeine，提交后这份旧权限会继续存活最多 5 分钟；若事务回滚，缓存也已经无意义地清空。典型后果是“撤销授权后用户仍能访问一段时间”。

**修复建议**：统一改为 `afterCommit` 失效。

```java
private void invalidateAccessAfterCommit() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                permissionCacheService.invalidateAccess();
            }
        });
    } else {
        permissionCacheService.invalidateAccess();
    }
}
```

把 `batchGrant/revoke/approve/createMenu...` 中的直接调用替换为该方法。

### M-2 refreshToken 无撤销机制，且刷新时不校验账号状态

**位置**：`AuthServiceImpl#refresh`、`AuthController#logout`、`JwtTokenProvider`

**问题描述**：登出只清 Cookie，旧 refreshToken 在 7 天内仍可继续换新；账号被停用（`FAKE_USER.ENABLED=0` 或 AS400 `*DISABLED`）后，只要手里还有 refreshToken 就能一直续期。Token 也没有 `jti`，无法做黑名单/轮换检测。

**修复建议**：给 Token 加 `jti`，登出时写入短期黑名单（单实例可用 Caffeine，多实例建议控制库表），刷新时校验账号状态并轮换旧 `jti`。

```java
// JwtTokenProvider.issue
.id(UUID.randomUUID().toString())
```

```java
// AuthServiceImpl.refresh
LoginUser claims = jwtTokenProvider.parseRefresh(refreshToken);
if (tokenRevocationService.isRevoked(claims.getId())) {
    throw new BusinessException(ErrorCode.UNAUTHORIZED);
}
if (!existsEnabled(server, claims.getUsername())) {
    throw new BusinessException(ErrorCode.UNAUTHORIZED, "账号已停用");
}
tokenRevocationService.revoke(claims.getId(), remainingTtl(claims));
```

```java
@PostMapping("/logout")
public ApiResponse<Void> logout(HttpServletRequest req, HttpServletResponse resp) {
    String refresh = CookieUtil.read(req, CookieUtil.REFRESH);
    if (refresh != null) authService.revokeRefresh(refresh);
    CookieUtil.clearTokens(resp, cookieSecure);
    CookieUtil.clearServer(resp, cookieSecure);
    return ApiResponse.ok();
}
```

### M-3 运维区“只认 ADMIN 来源”只写在注释和巡检里，求值层没有强制

**位置**：`AccessEvaluator#compute`、`PermissionConsistencyChecker` 注释

**问题描述**：`PermissionConsistencyChecker` 声称“求值层已保证 OPS 只认 ADMIN 来源（见 AccessEvaluator）”，但 `AccessEvaluator.compute` 只按 subject 聚合，完全没有判断 `grant.getSource()` 或菜单 `ZONE`。当前写入口（`batchGrant`、审批）确实限制了 OPS，但历史数据、手工修库或未来新增写入口一旦产生非 ADMIN 的 OPS 授权，求值层会直接放行。

**修复建议**：在 `compute` 聚合前按菜单 ZONE 过滤来源。

```java
String zone = norm(byKey.get(menuKey).getZone());
if (ZONE_OPS.equals(zone) && !SOURCE_ADMIN.equalsIgnoreCase(grant.getSource())) {
    continue; // 运维区只接受管理员直授
}
```

需要先构建 `byKey`，或在聚合前一次性查出菜单 ZONE 映射，避免循环查库。

### M-4 Excel 导入事务包住了整个文件解析，且批量 SQL 使用 MySQL 方言

**位置**：`OrderServiceImpl#importExcel`、`api/src/main/resources/mapper/OrderMapper.xml#insertBatch`

**问题描述**：`@Transactional` 方法一开始就 `FastExcel.read(...)` 解析整个文件，事务和数据库连接被长时间占用；文件越大，锁持有越久。另外 `insertBatch` 使用 `NOW()`，切到真实 AS400（`fake-mode=false`、DB2 方言）后该 SQL 直接失败。

**修复建议**：解析/校验放到事务外，只把批量写入放进事务；时间用绑定参数而不是 `NOW()`。

```java
public ImportResultVO importExcel(InputStream in) {
    List<RowData> rows = parseAndValidate(in);       // 无事务
    if (hasError(rows)) throw ...;
    return importWriter.saveAll(rows);               // 独立 Bean，@Transactional
}
```

```xml
INSERT INTO ORDERS (CUSTOMER_NAME, AMOUNT, STATUS, REMARK_HTML, VERSION, CREATE_TIME, UPDATE_TIME)
VALUES
<foreach collection="list" item="item" separator=",">
    (#{item.customerName}, #{item.amount}, #{item.status}, #{item.remarkHtml},
     0, #{item.createTime}, #{item.updateTime})
</foreach>
```

### M-5 导出接口一次性 `selectList(null)`，没有上限也没有流式分页

**位置**：`OrderServiceImpl#exportExcel/exportPdf`

**问题描述**：订单表增长后，导出会把全表加载进 JVM；PDF 还会在内存中构建整个文档。并发导出几次就可能 OOM，且请求没有行数上限。

**修复建议**：分页拉取并限制最大导出行数；PDF 按页写入。

```java
private static final int EXPORT_PAGE_SIZE = 2000;
private static final int EXPORT_MAX_ROWS = 50_000;

for (int pageNo = 1, fetched = 0; fetched < EXPORT_MAX_ROWS; pageNo++) {
    Page<Order> page = new Page<>(pageNo, EXPORT_PAGE_SIZE, false);
    List<Order> batch = orderMapper.selectPage(page,
            new LambdaQueryWrapper<Order>().orderByAsc(Order::getOrderId)).getRecords();
    if (batch.isEmpty()) break;
    writeBatch(batch);
    fetched += batch.size();
}
```

### M-6 “我的申请 / 待我审批”后端分页但响应不带总数，前端也没有分页器

**位置**：`AccessRequestService#myRequests/inbox`、`AccessController#mine/inbox`、`web/src/views/AccessManage.vue`

**问题描述**：Controller 接收 `page/size`，Service 也做了分页，但返回 `List`，`total` 丢失；前端固定只取默认 200 条且没有分页控件。待审批超过 200 条时，后面的申请单在界面上永远看不到，属于“审批漏单”。此外 `toVO` 每行都调用 `accessEvaluator.evaluate` 和 `groupQueryService.queryGroups`，冷缓存时是典型 N+1。

**修复建议**：返回 `PageResult<AccessRequestVO>`，前端接 `AppPagination`；批量预加载用户组与权限求值结果。

```java
IPage<AccessRequest> paged = accessRequestMapper.selectPage(new Page<>(pageNo, pageSize), qw);
Map<String, AccessEvaluator.Evaluation> evalByUser = paged.getRecords().stream()
        .map(AccessRequest::getUsername).distinct()
        .collect(Collectors.toMap(u -> u,
                 u -> accessEvaluator.evaluate(u, groupQueryService.queryGroups(u))));
List<AccessRequestVO> vos = paged.getRecords().stream()
        .map(r -> toVO(r, scopes.get(r.getMenuKey()), evalByUser.get(r.getUsername())))
        .toList();
return new PageResult<>(vos, paged.getTotal(), pageNo, pageSize);
```

### M-7 批量授权逐行 `select` + 逐行写审计，事务粒度过大

**位置**：`AccessGrantService#batchGrant/upsert/validateMenuKeys`

**问题描述**：`validateMenuKeys` 已经校验过菜单，但 `upsert` 又对每个 `(subject, menu)` 执行一次 `menuPermissionMapper.selectById` 和一次 `accessGrantMapper.selectOne`。10 个用户 × 20 个菜单 = 400+ 次查询，全部在一个事务里，还逐行写审计。

**修复建议**：先一次性查出已存在的授权与菜单，内存匹配后批量 `insert/update`；审计只写一条汇总，限制单次批量上限（如 500 对）。

```java
List<AccessGrant> existing = accessGrantMapper.selectList(new LambdaQueryWrapper<AccessGrant>()
        .eq(AccessGrant::getSubjectType, type)
        .in(AccessGrant::getSubjectId, subjects)
        .in(AccessGrant::getMenuKey, menus));
Map<String, AccessGrant> byKey = existing.stream()
        .collect(Collectors.toMap(g -> g.getSubjectId() + "|" + g.getMenuKey(), g -> g));
```

### M-8 `expireDays` 允许为空，审批通过后生成“永久授权”

**位置**：`AccessRequestCreateDTO`、`AccessRequestService#approve`

**问题描述**：DTO 只写了 `@Min/@Max`，没有 `@NotNull`；`approve` 中 `expireDays == null ? null : now.plusDays(...)`，`EXPIRE_AT=NULL` 在求值层表示永不过期。客户端只要不传 `expireDays`，就能申请到永久权限。

**修复建议**：

```java
@NotNull(message = "有效期不能为空")
@Min(1) @Max(365)
private Integer expireDays;
```

Service 再加兜底：`int days = request.getExpireDays() == null ? 30 : request.getExpireDays();`，并设置系统级最大有效期。

### M-9 修改菜单时逐节点查子菜单，且没有防止父子环

**位置**：`AdminServiceImpl#updateMenu/validateSubtreeZone`

**问题描述**：BFS 每弹出一个节点就 `selectList(parentKey=...)`，菜单树越大查询越多；同时没有校验 `parentKey == menuKey` 或 A→B→A 的环。形成环后 `buildTree` 找不到根，整个子树从侧边栏消失。

**修复建议**：一次查出全部菜单，在内存构建 `childrenMap` 后遍历，并显式拒绝自引用与环。

```java
Map<String, List<MenuPermission>> childrenMap = menuPermissionMapper.selectList(null).stream()
        .filter(m -> m.getParentKey() != null)
        .collect(Collectors.groupingBy(MenuPermission::getParentKey));

if (menu.getMenuKey().equalsIgnoreCase(menu.getParentKey())) {
    throw new BusinessException(ErrorCode.BAD_REQUEST, "父菜单不能是自己");
}
Set<String> visited = new HashSet<>();
Deque<MenuPermission> queue = new ArrayDeque<>(List.of(menu));
while (!queue.isEmpty()) {
    MenuPermission current = queue.poll();
    if (!visited.add(current.getMenuKey())) {
        throw new BusinessException(ErrorCode.BAD_REQUEST, "菜单父子关系存在环");
    }
    queue.addAll(childrenMap.getOrDefault(current.getMenuKey(), List.of()));
}
```

### M-10 Controller 承载业务逻辑，管理接口直接返回 Entity

**位置**：`AccessController#catalog`、`AdminAccessController#grants/approvers`、`AdminController#listMenus`

**问题描述**

- `AccessController.catalog()` 直接注入 `MenuPermissionMapper`，在 Controller 里做过滤、映射，事务/缓存/审计都无法复用；
- `AdminAccessController` 返回 `List<AccessGrant>`、`List<AccessApprover>` 实体，`AdminController` 返回 `MenuPermission` 实体。实体字段会随数据库演进直接暴露给前端，违反 DTO/VO 分层约定。

**修复建议**：把目录查询下沉到 `AccessCatalogService`，返回 `CatalogItemVO`；管理接口定义 `AccessGrantVO`、`AccessApproverVO`、`MenuAdminVO`。

```java
@GetMapping("/grants")
public ApiResponse<List<AccessGrantVO>> grants(...) {
    return ApiResponse.ok(accessGrantService.listGrants(...).stream()
            .map(AccessGrantVO::from).toList());
}
```

### M-11 工作台聚合了多个不同权限的接口，普通用户每次进入都报错

**位置**：`web/src/views/Workbench.vue#load`

**问题描述**：工作台只要求登录，但固定调用 `/orders`、`/inventory`、`/monitor/jobs`。只有登录权限、没有 `ORDER`/`INVENTORY_QUERY`/`MONITOR_JOB` 的用户会收到 403，页面弹出“部分数据加载失败”。

**修复建议**：后端提供 `GET /api/v1/dashboard/summary`，由服务端按当前用户权限决定返回哪些统计项；或前端按 `menuStore` 判断后再发请求。

```js
const tasks = []
if (menuStore.canUse('ORDER')) tasks.push(safeFetch(() => getOrders({ page: 1, size: 1 }), 'orders'))
if (menuStore.canUse('INVENTORY_QUERY')) tasks.push(safeFetch(() => getInventories({ page: 1, size: 1 }), 'inventory'))
if (menuStore.canUse('MONITOR_JOB')) tasks.push(safeFetch(() => getMonitorJobs(), 'jobs'))
await Promise.all(tasks)
```

更推荐后端聚合，避免前端复制权限判断。

### M-12 切换 LPAR 时“服务端已切换、前端状态未切换”，失败后状态错位

**位置**：`web/src/stores/server.js#switchTo`

**问题描述**：`switchServer` 成功后服务端已经重签 Token、写 Cookie，但前端要等 `fetchMenus()` 成功后才 `apply(data)`。若 `fetchMenus` 失败，`current` 仍是旧 LPAR，而之后所有请求都路由到新 LPAR，界面显示与实际数据源不一致。

**修复建议**：切换成功后立即应用服务器状态，再拉菜单；拉菜单失败时尽力切回原服务器并刷新状态。

```js
async switchTo(server) {
  const previous = this.current
  const data = unwrap(await switchServer(server)) || {}
  this.apply(data, server)
  try {
    await useMenuStore().fetchMenus()
    return data
  } catch (error) {
    await switchServer(previous).catch(() => {})
    await this.fetchServers().catch(() => {})
    throw error
  }
}
```

### M-13 编辑订单时把乐观锁 `version` 暴露成可编辑输入框

**位置**：`web/src/views/Orders.vue` 编辑弹窗

**问题描述**：`<el-input-number v-model="form.version" />` 允许用户手工改版本号。乐观锁的意义是“只允许覆盖我读到的那个版本”，可编辑后就变成“只要填对当前版本就能覆盖”，也容易因误改导致无意义的 409。

**修复建议**：版本号只读展示或完全隐藏，提交时仍从表单携带原值。

```html
<el-form-item v-if="isEdit" :label="t('common.version')">
  <el-input :model-value="form.version" disabled />
</el-form-item>
```

### M-14 前端实际是 JavaScript，未使用 TypeScript

**位置**：`web/package.json`、`web/src/**/*.js`、`web/src/**/*.vue`

**问题描述**：项目声明使用 Vue 3 + TypeScript，但实际全部是 `.js`，没有 `typescript`、`vue-tsc`，也没有 API 类型定义。C-1 这种“后端不接收筛选字段”的问题，如果有请求/响应类型和生成式客户端，编译期就能暴露。

**修复建议**：增量 TypeScript：

1. 安装 `typescript`、`vue-tsc`，`tsconfig.json` 打开 `allowJs`，先对 `api/`、`stores/`、`composables/` 做类型化；
2. 用 OpenAPI/springdoc 生成后端契约类型，前端请求函数统一返回 `ApiResponse<T>`；
3. `npm run build` 中加入 `vue-tsc --noEmit`，让契约漂移在 CI 失败。

### M-15 默认配置带 `root/root`、`fake-mode=true` 与明文演示密码

**位置**：`api/src/main/resources/application.yml`、`AuthServiceImpl#validateSignon`、`C8__access_grant.sql`

**问题描述**：数据源密码默认 `root`，`fake-mode` 默认 `true`；fake 模式直接执行 `WHERE PASSWORD = ?` 明文比对，种子账号密码是 `123456`。如果生产环境漏配 `FAKE_MODE`/`MYSQL_PASSWORD`，应用会以演示认证方式启动。

**修复建议**：生产默认关闭 fake 模式，密码不设默认值，启动时做环境断言。

```yaml
app:
  fake-mode: ${FAKE_MODE:false}
  mysql:
    password: ${MYSQL_PASSWORD}   # 不提供默认值，缺失即启动失败
```

```java
@PostConstruct
void guard() {
    if (fakeMode && Arrays.asList(env.getActiveProfiles()).contains("prod")) {
        throw new IllegalStateException("生产环境禁止 fake-mode");
    }
}
```

真实 AS400 模式应改为 JTOpen `validateSignon`，永远不要在数据库中存明文密码。

### M-16 监控接口无分页/上限

**位置**：`MonitorServiceImpl#jobs/performance/messages/system`

**问题描述**：四个方法都是 `selectList` 全表返回并按时间排序，没有 `limit`。监控表通常是持续写入的时序数据，几个月后单次请求可能返回数十万行。

**修复建议**：默认只返回最近 N 条/最近 24 小时，并提供分页参数。

```java
return jobMapper.selectPage(new Page<>(1, 200),
        new LambdaQueryWrapper<MonitorJob>()
                .orderByDesc(MonitorJob::getCreateTime))
        .getRecords().stream().map(e -> copy(e, MonitorJobVO.class)).toList();
```

---

## 5. 优化级 Minor

| ID | 位置 | 问题 | 建议 |
|---|---|---|---|
| m-1 | `MenuPermissionServiceImpl#getMenus` 匿名分支 | 只按 `ZONE=PUBLIC` 过滤，停用的公共菜单仍显示 | 复用 `isActive(menu)` |
| m-2 | `InventoryServiceImpl#pageInventories/pageLocations` | `LIKE '%kw%'` 全表扫描 | 改前缀匹配 `likeRight`，或引入全文检索；确认 `STATUS` 索引 |
| m-3 | `TraceIdFilter`、`AuditLogAspect#currentIp` | 直接信任客户端 `X-Trace-Id`、`X-Forwarded-For` | 校验格式/长度，只信任受控代理写入的 XFF |
| m-4 | `IdBackfillVerifier` | `getKey()==null` 或删除前异常会残留探针订单 | `try/finally` 删除，或改用临时表/元数据检查 |
| m-5 | `AccessGrantService#parseExpireAt` | 非法格式抛 `DateTimeParseException` → 500 | 捕获后抛 `BAD_REQUEST` 并给出格式提示 |
| m-6 | `OrderController#exportExcel/exportPdf` | 先提交响应头再写流，异常无法回信封 | 先写临时文件/字节数组，成功后再设置响应头 |
| m-7 | `Orders.vue` 备注预览 | `v-html` 仅依赖后端清洗 | 前端再加 DOMPurify 纵深防御 |
| m-8 | `PermissionManage.vue` / `AccessManage.vue` / `RouteManage.vue` / `MenuManage.vue` | 授权表、菜单表单、`expired/statusType` 重复 | 抽 `GrantTable.vue`、`MenuFormDialog.vue`、`useGrants()` |
| m-9 | `styles.css`、`AccessManage.vue`、`PermissionManage.vue` | `.app-main` padding 16px + 页面再 16px；`.count` 全局与 scoped 重复 | 页面容器统一由布局提供间距，删除业务页重复样式 |
| m-10 | 所有 `Long` 主键 VO | 当前自增安全，切雪花后 JS 精度丢失 | VO 层统一 `ToStringSerializer` 或返回 String |
| m-11 | `AccessApproverService#addApprovers` | 自调用 `addApprover`，事务注解不生效；未写 `rollbackFor` | 抽独立 Bean 或合并逻辑；统一 `rollbackFor = Exception.class` |
| m-12 | `AccessApproverService#removeApprover`、`AdminServiceImpl#deleteMenu` | 删除不存在记录仍返回成功 | 先查后删，抛 `RECORD_NOT_FOUND` |
| m-13 | `MenuPermissionServiceImpl#getMenus` | 每次 `/menus` 都查库判 `isAdmin` | 并入 `Evaluation` 或单独缓存，授权变更时失效 |
| m-14 | `SecurityConfig` | CSRF 关闭，仅靠 `SameSite=Strict` | 非 GET 校验 Origin/Referer，或启用 CSRF Token |
| m-15 | `NotificationController#currentUsername` | `new BusinessException(1002, ...)` 魔法值 | 统一用 `ErrorCode.UNAUTHORIZED` |

---

## 6. 修复顺序与步骤

### 6.0 排序原则

1. **先堵权限与令牌漏洞，再修功能契约**：C-2/C-4 影响面最大，且改动相对独立。
2. **先改后端契约，再改前端状态**：C-1 先定义查询 DTO，C-3/M-11/M-12 再对齐前端。
3. **先加测试再改行为**：每个批次先补一条能复现问题的回归用例，避免“修好了但下次又漂移”。
4. **迁移只增不改**：已执行脚本不可修改；新增 `C15`、`C16`…，并确保四个业务库都能跑。
5. **每批次独立可发布**：一个批次一个 PR，避免把权限、性能、重构混在一起导致回滚困难。

### 6.1 总体路线图

| 批次 | 目标 | 包含问题 | 预估 | 可发布 |
|---|---|---|---|---|
| 批次 0 | 基线与回归护栏 | — | 0.5 人日 | 否 |
| 批次 1 | 阻塞级安全与契约 | C-1、C-2、C-3、C-4、M-15 | 1.5–2 人日 | 预发 |
| 批次 2 | 认证与权限正确性 | M-1、M-2、M-3、M-8 | 1.5 人日 | 预发/生产 |
| 批次 3 | 性能与分页契约 | M-4、M-5、M-6、M-7、M-9、M-16 | 2–3 人日 | 生产前 |
| 批次 4 | 分层与前端一致性 | M-10、M-11、M-12、M-13、M-14 | 2–3 人日 | 迭代 |
| 批次 5 | Minor 清理 | m-1 ~ m-15 | 1 人日 | 迭代 |

> 如果只有一个开发资源，建议严格按批次串行；如果前后端可并行，批次 1 中 C-1/C-2 后端与 C-3 前端可并行，但 C-2 的迁移脚本必须先合并。

---

### 6.2 批次 0：基线与回归护栏（0.5 人日）

**目标**：在改代码前锁定现状，确保每个问题都有可复现的失败用例。

**步骤**

1. 建分支并确认工作区干净：

   ```bash
   git status
   git switch -c fix/code-review-2026-11-29
   ```

2. 跑一遍现有门禁，记录基线（失败也要记录，不能假定全绿）：

   ```bash
   cd api && mvn -q -DskipTests compile && mvn test
   cd ../web && npm run check && npm test && npm run build
   ```

3. 补三条最小回归用例：

   | 用例 | 位置 | 断言 |
   |---|---|---|
   | 订单筛选契约 | `api/src/test/java/.../OrderServiceImplTest.java` | 传入 `customerName/status` 时，`LambdaQueryWrapper` 的 SQL 片段包含两个条件；不传时不包含 |
   | 路由守卫 fail-closed | `web/src/router/__tests__/guard.spec.js` | 菜单列表为空时访问 `/orders` 被 `next(false)` 拦截 |
   | 登录响应不含 refreshToken | `api/src/test/java/.../AuthControllerTest.java` | JSON 序列化结果不含 `refreshToken` 字段 |

4. 写一个接口冒烟脚本（可用 `curl` 或 HTTP 文件），覆盖：
   - `GET /api/v1/orders?customerName=客户A&status=PENDING`
   - 只读用户 `POST /api/v1/inventory`
   - 登录响应体字段
   - `POST /api/v1/auth/logout` 后 `POST /api/v1/auth/refresh`

**完成标准**：三条用例中至少两条在修复前失败；冒烟脚本可在本地一键执行。

---

### 6.3 批次 1：阻塞级安全与契约（1.5–2 人日）

#### Step 1（0.25 人日）C-4：移除响应体中的 refreshToken

**修改文件**

- `api/.../auth/dto/TokenVO.java`：保留内部使用，但不再直接作为 HTTP 响应；
- 新增 `api/.../auth/dto/LoginResultVO.java`；
- `AuthController#login/refresh` 改为返回 `LoginResultVO`。

**操作**

1. 新增 `LoginResultVO(String username, long expiresIn)`。
2. `login` 与 `refresh` 返回 `new LoginResultVO(...)`。
3. 全局搜索 `refreshToken`，确认没有其他 Controller 把它序列化。
4. 前端无需改动（当前未读取该字段）。

**验证**

```bash
curl -i -X POST http://localhost:8880/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"ITADMIN","password":"123456","server":"US400CND"}'
```

断言：响应 JSON 只有 `username/expiresIn`；`Set-Cookie` 中仍有 `access_token`、`refresh_token`，且带 `HttpOnly`。

**完成标准**：响应体不含任何 token；登录/刷新/登出流程手工验证通过。

---

#### Step 2（0.5 人日）C-1：订单筛选契约

**修改文件**

- 新增 `api/.../order/dto/OrderPageQuery.java`
- `OrderController#page`
- `OrderService#pageOrders` 签名与实现
- `api/src/test/java/.../OrderServiceImplTest.java`
- 前端 `Orders.vue` 无需改参数名，确认 `getOrders(query)` 仍传 `customerName/status`

**操作**

1. 用 `OrderPageQuery` 替换 `PageQuery`，加 `@Size/@Min/@Max`。
2. Service 用 `LambdaQueryWrapper` 拼接 `like/eq`，并加 `orderByDesc(Order::getOrderId)`。
3. 补测试：传参时 wrapper 包含条件；不传时为空。
4. 手工验证分页：第 1 页与第 2 页无重复 ID。

**验证**

```bash
curl -s 'http://localhost:8880/api/v1/orders?page=1&size=2&customerName=客户A&status=PENDING' \
  -H 'Cookie: ...'
```

断言：`records` 全部满足客户名包含“客户A”且状态为 `PENDING`；`total` 与手工 `count` 一致。

**完成标准**：筛选、分页、总数三者一致；无 `ORDER` 权限用户请求返回 403。

---

#### Step 3（0.5 人日）C-2：库存写权限拆分

**修改文件**

- 新增 `api/src/main/resources/db/migration/common/C15__inventory_manage_permission.sql`
- `api/.../common/constants/MenuKeys.java`
- `InventoryController`
- `web/src/views/InventoryQuery.vue`（按钮显隐，可选）
- `web/src/stores/menu.js`（增加 `canUse`/`levelOf` getter）

**操作**

1. 先合并 C15，确认四个业务库都执行成功：

   ```sql
   SELECT VERSION FROM SCHEMA_VERSION WHERE VERSION = 'C15';
   SELECT MENU_KEY, MENU_TYPE, VISIBLE FROM MENU_PERMISSION WHERE MENU_KEY = 'INVENTORY_MANAGE';
   ```

2. `MenuKeys` 增加 `INVENTORY_MANAGE` 并加入 `ALL`，否则启动巡检拒绝。
3. Controller：GET 改 `canView('INVENTORY_QUERY')`；POST/PUT/DELETE 改 `canUse('INVENTORY_MANAGE')`。
4. 如果 C15 给 `GRPINV` 授了 `USE`，现有演示用户行为不变；如果要收紧，删除该授权并在发布说明中标注。
5. 前端按钮显隐依赖 `/menus` 的 `capabilities`；如果本次不做 `capabilities`，至少保证 403 时 `showError` 有明确提示。

**验证**

- 用只有 `INVENTORY_QUERY` 的账号：`GET` 200，`POST/PUT/DELETE` 403。
- 用 `GRPINV` 账号：读写均 200（如果保留了 C15 的授权）。
- 启动日志无 `PermissionConsistencyChecker` 报错。

**完成标准**：只读账号无法写库存；启动巡检通过；四个 LPAR 行为一致。

---

#### Step 4（0.25 人日）C-3：路由守卫 fail-closed

**修改文件**

- `web/src/router/index.js`
- `web/src/router/__tests__/guard.spec.js`
- `web/src/views/Workbench.vue` 或路由 meta（如需白名单）

**操作**

1. 把 `if (menu && menu.canAccess === false)` 改为 `if (!menu || menu.canAccess === false)`。
2. 给 `workbench` 这类无菜单键页面去掉 `meta.menuKey`，或在守卫里显式白名单。
3. 补 Vitest：菜单为空访问 `/orders` 应被拦截。

**验证**

- 无 `ORDER` 权限账号直接访问 `/orders`：不发起 `/orders` 请求，提示无权限。
- 有 `ORDER` 权限账号：正常进入。
- `/workbench`、`/help`、`/about`：不受影响。

**完成标准**：所有 LOGIN 级页面在菜单缺失时都不会挂载；无控制台报错。

---

#### Step 5（0.25 人日）M-15：配置安全默认值

**修改文件**

- `api/src/main/resources/application.yml`
- `api/src/main/resources/application-ibmi.yml`（如有覆盖）
- 新增 `@PostConstruct` 环境断言（可放在 `SecurityConfig` 或独立 `StartupGuard`）

**操作**

1. `fake-mode` 默认值改 `false`；`app.mysql.password` 去掉 `root` 默认值。
2. 本地开发用 `.env` 或启动参数显式设置 `FAKE_MODE=true`、`MYSQL_PASSWORD=root`。
3. 增加 `prod` profile 下禁止 `fake-mode` 的断言。
4. 更新 `docs/本地启动与测试指南.md` 的启动命令。

**验证**

```bash
# 不设置 MYSQL_PASSWORD 时应启动失败，而不是连 root/root
cd api && mvn spring-boot:run
```

**完成标准**：默认配置不会静默使用演示认证；本地指南可复现启动。

---

### 6.4 批次 2：认证与权限正确性（1.5 人日）

#### Step 6（0.5 人日）M-1：缓存失效移到事务提交后

**修改文件**

- `AccessGrantService`
- `AccessRequestService`
- `AdminServiceImpl`
- 可新增 `PermissionCacheService#invalidateAccessAfterCommit/invalidateMenusAfterCommit`

**操作**

1. 在 `PermissionCacheService` 增加 `afterCommit` 包装方法。
2. 替换所有事务内直接 `invalidateAccess/invalidateMenus` 的调用。
3. 保留 `reloadPermissions` 管理接口的立即失效语义（它本身不在业务事务里）。

**验证**

- 撤销授权后立刻请求受保护接口，应马上 403，而不是最多等 5 分钟。
- 事务回滚场景（例如批量授权中途抛异常）不应清空缓存。

**完成标准**：撤销/授权/菜单变更后，下一次请求即生效；无“缓存回填旧权限”窗口。

---

#### Step 7（0.75 人日）M-2：refreshToken 吊销与账号状态校验

**修改文件**

- `JwtTokenProvider`：签发时加 `jti`
- `AuthServiceImpl#refresh/logout`
- 新增 `TokenRevocationService`（Caffeine 或控制库表）
- 如用数据库：新增 `C16__token_revocation.sql`（本次实际采用进程内黑名单，未新增表）

**操作**

1. 签发 access/refresh 时写入 `jti`。
2. `logout` 解析 refreshToken 的 `jti` 并拉黑，TTL 设为 token 剩余有效期。
3. `refresh` 先查黑名单，再 `existsEnabled(server, username)`，成功后吊销旧 `jti` 并签发新 token。
4. 增加定时清理过期黑名单记录（或依赖 Caffeine TTL）。

**验证**

- 登录 → 登出 → 用旧 refreshToken 调 `/auth/refresh`：401。
- 停用账号 → 用旧 refreshToken 刷新：401。
- 正常刷新：返回新 Cookie，旧 refreshToken 再次使用失败（轮换）。

**完成标准**：登出/停用即时生效；刷新轮换不可重放。

---

#### Step 8（0.25 人日）M-3 + M-8：OPS 来源与有效期

**修改文件**

- `AccessEvaluator#compute`
- `AccessRequestCreateDTO`
- `AccessRequestService#approve`

**操作**

1. `compute` 聚合前按菜单 ZONE 过滤：OPS 只接受 `SOURCE=ADMIN`。
2. `expireDays` 加 `@NotNull`；Service 兜底默认 30 天并限制最大 365 天。
3. 补单测：
   - 手工插入 `BASELINE` 的 OPS 授权，`evaluate` 结果 level 仍为 0；
   - 不传 `expireDays` 的请求返回 400。

**完成标准**：OPS 授权来源在求值层强制；永久授权无法通过省略字段获得。

---

### 6.5 批次 3：性能与分页契约（2–3 人日）

#### Step 9（0.5 人日）M-6：审批分页闭环

**修改文件**

- `AccessController#mine/inbox`
- `AccessRequestService#myRequests/inbox`
- `web/src/views/AccessManage.vue`
- `web/src/api/access.js`

**操作**

1. 后端返回 `PageResult<AccessRequestVO>`，保留 `page/size` 校验（`@Min/@Max`）。
2. `toVO` 改为批量预加载用户组与 Evaluation，去掉逐行查询。
3. 前端“我的申请”“待我审批”两个 tab 接 `AppPagination`，默认 20 条。
4. 增加“超过 200 条仍能看到第 201 条”的测试数据验证。

**完成标准**：分页、总数、审批操作在 500 条数据下均正常。

---

#### Step 10（0.5 人日）M-7：批量授权改为批量查询/写入

**修改文件**

- `AccessGrantService#batchGrant/upsert`

**操作**

1. 入口限制 `subjectIds.size() * menuKeys.size() <= 500`，超出返回 400。
2. 一次性查询现有授权与菜单，内存匹配。
3. 新增行批量 `insert`，变更行批量 `update`；审计只写一条汇总（含数量与新值）。
4. 保留 `UNCHANGED` 语义，避免无意义写入。

**完成标准**：500 对授权在 1 个事务内完成，查询次数从 O(N×M) 降到常数级。

---

#### Step 11（0.5 人日）M-9：菜单树一次加载 + 环检测

**修改文件**

- `AdminServiceImpl#validateSubtreeZone`
- 可新增 `MenuTreeValidator`

**操作**

1. 一次 `selectList(null)` 构建 `childrenMap`。
2. BFS/DFS 校验 ZONE 一致性，同时在 `visited` 重复时抛“存在环”。
3. 校验 `parentKey != menuKey`。
4. 补单测：自引用、A→B→A、跨 ZONE 三种场景均返回 400。

**完成标准**：菜单修改不再逐节点查库；脏父子关系被拒绝而不是静默消失。

---

#### Step 12（1 人日）M-4 + M-5：导入/导出资源边界

**修改文件**

- `OrderServiceImpl#importExcel/exportExcel/exportPdf`
- `api/src/main/resources/mapper/OrderMapper.xml#insertBatch`
- 可新增 `OrderImportWriter`、`OrderExportService`

**操作**

1. 解析/校验移到事务外；写入抽到独立 Bean 的 `@Transactional` 方法。
2. `insertBatch` 改为绑定 `createTime/updateTime`，移除 `NOW()`。
3. 导出分页拉取，限制 `EXPORT_MAX_ROWS`；超过上限返回明确提示或截断并告知。
4. PDF 按页写入，避免整文档常驻内存。
5. 增加 1 万行导入/导出的冒烟测试，观察堆内存。

**完成标准**：导入不再长时间持有事务；导出内存占用与行数线性可控；DB2 模式下 SQL 可执行。

---

#### Step 13（0.25 人日）M-16：监控查询加上限

**修改文件**：`MonitorServiceImpl`

**操作**：四个方法改为 `selectPage(new Page<>(1, 200), ...)`，或增加 `since` 时间参数；前端 `MonitorPage.vue` 如需查看更多，加分页或“最近 24 小时”筛选。

**完成标准**：单次响应不超过 200 行；页面加载时间稳定。

---

### 6.6 批次 4：分层与前端一致性（2–3 人日）

#### Step 14（1 人日）M-10：VO 化与 Controller 瘦身

**修改文件**

- 新增 `AccessGrantVO`、`AccessApproverVO`、`MenuAdminVO`
- `AdminAccessController`、`AdminController`
- 新增 `AccessCatalogService`，`AccessController#catalog` 下沉

**操作**

1. 管理接口全部返回 VO，禁止 Entity 出 Controller。
2. `catalog` 的过滤/映射移到 Service，Controller 只调用。
3. 前端字段名保持不变，避免二次契约变更；如必须改，先加兼容字段再删除旧字段。

**完成标准**：Controller 无 Mapper 注入；管理接口响应不含内部字段（如 `requestedBy/approvedBy`）。

---

#### Step 15（0.5 人日）M-11：工作台按权限聚合

**修改文件**

- 新增 `DashboardController` / `DashboardService`（推荐）
- `web/src/views/Workbench.vue`
- `web/src/stores/menu.js` 增加 `canUse`

**操作**

1. 后端 `GET /api/v1/dashboard/summary` 返回 `{ servers, orders, inventory, jobs }`，每项按当前用户权限决定是否包含。
2. 前端只发一个请求；无权限的卡片显示“无权限”而不是报错。
3. 保留 `useServerReload` 切换 LPAR 后刷新。

**完成标准**：只有登录权限的用户进入工作台无 403 弹窗；有权限用户数据完整。

---

#### Step 16（0.5 人日）M-12 + M-13：切换一致性与版本只读

**修改文件**

- `web/src/stores/server.js#switchTo`
- `web/src/views/Orders.vue`

**操作**

1. `switchTo` 成功后立即 `apply`，失败时尽力切回并刷新。
2. 订单编辑弹窗的 `version` 改为 disabled 展示，提交仍携带 `form.version`。
3. 手工验证：断网/后端 500 时切换 LPAR，界面与下一次请求的服务器一致。

**完成标准**：切换失败不会出现“显示旧 LPAR、请求新 LPAR”；版本号不可篡改。

---

#### Step 17（1–2 人日，可迭代）M-14：TypeScript 增量迁移

**修改文件**

- `web/package.json`、新增 `tsconfig.json`
- `web/src/api/*.js` → `.ts`（优先）
- `web/src/stores/*.js` → `.ts`
- CI 增加 `vue-tsc --noEmit`

**操作**

1. 安装 `typescript`、`vue-tsc`，`allowJs: true`、`checkJs: false`，先不阻断构建。
2. 定义 `ApiResponse<T>`、`PageResult<T>`、`OrderVO`、`InventoryVO`、`MenuVO` 等类型。
3. 优先把 `api/` 与 `stores/` 改为 `.ts`，组件逐步跟进。
4. CI 先跑 `vue-tsc --noEmit` 作为非阻断检查，稳定后改为阻断。

**完成标准**：请求/响应类型可被编译器检查；新增接口字段漂移能在 CI 暴露。

---

### 6.7 批次 5：Minor 清理（1 人日）

建议按三个 PR 分组，避免一次性大改：

| PR | 内容 | 涉及 |
|---|---|---|
| PR-1 错误处理与资源 | m-4、m-5、m-6、m-12、m-15 | `IdBackfillVerifier`、`parseExpireAt`、导出响应、删除接口、错误码 |
| PR-2 查询与缓存细节 | m-1、m-2、m-3、m-10、m-13 | 匿名菜单、`LIKE`、TraceId/XFF、Long 序列化、`isAdmin` 缓存 |
| PR-3 前端重复与样式 | m-7、m-8、m-9、m-11、m-14 | DOMPurify、`GrantTable`/`MenuFormDialog`、CSS、事务注解、CSRF |

每个 PR 的验收：

- `mvn test`、`npm run check`、`npm test`、`npm run build` 全绿；
- 至少一条针对该问题的回归用例；
- 不改变现有接口字段（除非在 PR 说明中标注为契约变更）。

---

## 7. 验收清单与回归命令

### 7.1 必测场景

| # | 场景 | 预期 | 对应问题 |
|---|---|---|---|
| 1 | `GET /orders?customerName=A&status=PENDING` | 只返回匹配记录，`total` 正确，翻页不重复 | C-1 |
| 2 | 只有 `INVENTORY_QUERY` 的账号 `POST /inventory` | 403 | C-2 |
| 3 | 无 `ORDER` 菜单账号直接访问 `/orders` | 被守卫拦截，不发请求 | C-3 |
| 4 | 登录响应体 | 不含 `refreshToken/accessToken` | C-4 |
| 5 | 登出后旧 refreshToken 刷新 | 401 | M-2 |
| 6 | 撤销授权后立即访问 | 403，无需等待 5 分钟 | M-1 |
| 7 | 手工插入 OPS 的 BASELINE 授权 | 求值仍为 0 | M-3 |
| 8 | 审批不传 `expireDays` | 400 | M-8 |
| 9 | 待审批 201 条 | 能翻到第 201 条 | M-6 |
| 10 | 1 万行 Excel 导入/导出 | 无 OOM，事务时间可控 | M-4/M-5 |
| 11 | 普通登录用户进入工作台 | 无 403 弹窗 | M-11 |
| 12 | 切换 LPAR 时后端 500 | 界面与请求服务器一致 | M-12 |

### 7.2 门禁命令

```bash
# 后端
cd api
mvn -q -DskipTests compile
mvn test

# 前端
cd ../web
npm run check
npm test
npm run build
```

> 迁移脚本变更后，必须额外在本地启动一次应用，确认 `DatabaseMigrationRunner` 在控制库 + 四个业务库都执行成功，并检查 `SCHEMA_VERSION` / `SCHEMA_CHECKSUM`。

### 7.3 权限回归矩阵

| 账号类型 | 订单读 | 订单写 | 库存读 | 库存写 | 库位读 | 审批箱 |
|---|---|---|---|---|---|---|
| 仅登录 | 403 | 403 | 403 | 403 | 403 | 空/403 |
| `GRPINV` | 403 | 403 | 200 | 200（若保留 C15 授权） | 200（若改 canView） | 按审批人配置 |
| `GRPSALES` | 200 | 200 | 403 | 403 | 403 | 按审批人配置 |
| `ITADMIN` | 200 | 200 | 200 | 200 | 200 | 全部 |

---

## 8. 发布、回滚与迁移注意事项

### 8.1 迁移规则

- 本次只新增 `C15`；迁移只增不改，不要修改 `C1…C14`，否则 checksum 校验会拒绝启动。
- `C15` 会在控制库 + 四个业务库各执行一次（`common` 脚本），必须保证幂等：`INSERT IGNORE` / `UPDATE ... WHERE`。
- 新增 `INVENTORY_MANAGE` 后，`PermissionConsistencyChecker` 会在每个 LPAR 校验该键存在且为 `MENU`；默认 LPAR 不满足会拒绝启动，其余 LPAR 只告警。
- 如果先发后端、后发前端，`INVENTORY_MANAGE` 的按钮显隐可能暂时缺失，但接口已鉴权，不会越权。

### 8.2 回滚策略

| 变更 | 回滚方式 |
|---|---|
| C-4 响应体 | 回滚 jar 即可；前端未依赖 token 字段 |
| C-2 权限拆分 | 回滚 jar 后写接口恢复旧行为；`C15` 新增数据保留，不影响旧代码 |
| C-1 查询 DTO | 回滚 jar；前端参数名未变 |
| C-3 路由守卫 | 回滚前端静态资源 |
| M-2 吊销 | 回滚 jar；进程内黑名单无 schema 变更，多实例部署需共享存储 |
| M-4/M-5 导出导入 | 回滚 jar；无 schema 变更（除 `insertBatch` SQL） |

> 迁移脚本不回滚删除，遵循“forward-only”；如必须撤销权限，新增 `C17` 做数据修正。

### 8.3 发布顺序建议

1. 合并并发布 `C15`（权限键）→ 后端 → 前端；
2. 发布 C-4、C-1、C-3；
3. 灰度验证第 7.1 节场景 1–4；
4. 发布批次 2（M-1/M-2/M-3/M-8），验证场景 5–8；
5. 批次 3、4 按迭代发布。

---

## 9. 附录：审查证据

### 9.1 关键文件

**后端**

- `api/src/main/java/com/iopsdesk/config/SecurityConfig.java`
- `api/src/main/java/com/iopsdesk/module/auth/controller/AuthController.java`
- `api/src/main/java/com/iopsdesk/module/auth/service/impl/AuthServiceImpl.java`
- `api/src/main/java/com/iopsdesk/module/auth/jwt/JwtTokenProvider.java`
- `api/src/main/java/com/iopsdesk/module/access/service/AccessEvaluator.java`
- `api/src/main/java/com/iopsdesk/module/access/service/AccessGrantService.java`
- `api/src/main/java/com/iopsdesk/module/access/service/AccessRequestService.java`
- `api/src/main/java/com/iopsdesk/module/order/controller/OrderController.java`
- `api/src/main/java/com/iopsdesk/module/order/service/impl/OrderServiceImpl.java`
- `api/src/main/java/com/iopsdesk/module/inventory/controller/InventoryController.java`
- `api/src/main/java/com/iopsdesk/module/admin/service/impl/AdminServiceImpl.java`
- `api/src/main/resources/mapper/OrderMapper.xml`
- `api/src/main/resources/db/migration/common/C1__control.sql`、`C8__access_grant.sql`、`C9__drop_legacy_permission.sql`

**前端**

- `web/src/router/index.js`
- `web/src/api/request.js`
- `web/src/stores/menu.js`、`server.js`
- `web/src/views/Orders.vue`、`InventoryQuery.vue`、`AccessManage.vue`、`Workbench.vue`
- `web/src/composables/useTablePage.js`
- `web/src/layout/LayoutHeaderActions.vue`

### 9.2 已确认无问题的点

- Mapper XML 未出现 `${}` 拼接，动态 SQL 使用 `#{}` 或 MyBatis-Plus 条件构造器；
- `SecurityConfig` 默认 `authenticated`，白名单仅登录/刷新/匿名菜单/LPAR 选项；
- 富文本写入路径（创建、更新、Excel 导入）均调用 `JsoupSanitizer`；
- 订单/库存更新使用 `@Version` 乐观锁，`Order` 的 `remarkHtml` 使用 `FieldStrategy.ALWAYS` 支持清空；
- 审批/撤回使用带 `STATUS='PENDING'` 的条件更新，避免并发重复处理；
- `@EnableScheduling`、`@EnableMethodSecurity`、`@EnableCaching` 均已启用。

### 9.3 未执行项

- 审查阶段未运行 `mvn test` / `npm run build`；实施后已运行并通过，结果见 10.1；
- 未启动应用做接口冒烟；
- 未验证四个 LPAR 的实际数据库迁移状态；
- 未做浏览器点击流验证（路由守卫结论来自代码静态分析）。

> 修复实施时，请以第 6 章的验证命令和第 7 章的验收清单为准，逐项勾选后再标记问题关闭。

---

## 10. 实施记录（2026-11-29）

### 10.1 范围与结论

按“改动小、收益高”的顺序实施了第 6 章批次 1–3 的主要项；**明确不进行 TypeScript 迁移**（M-14）。
运行验证结果：

- `cd api && mvn -q -DskipTests compile`：通过；
- `cd api && mvn test`：39 个测试全部通过（含第 10.5 节新增的 19 个回归测试）；
- `cd web && npm run check`：i18n 与 22 条路由契约通过；
- `cd web && npm test`：15 个测试全部通过；
- `cd web && npm run build`：生产构建通过（仅有既有 chunk 体积/动态导入告警）。

未执行：数据库迁移实际执行、应用启动巡检、浏览器点击流与四台 LPAR 联调。

### 10.2 已实施项

| 编号 | 状态 | 实施内容 |
|---|---|---|
| C-4 | 已修复 | 登录/刷新响应改为 `LoginResultVO`，只返回 `expiresIn`，token 仅走 HttpOnly Cookie |
| C-3 | 已修复 | 路由守卫改为 `!menu || canAccess===false` 拒绝；`WORKBENCH`/`TABS_DEMO` 作为登录即可访问的固定页单独放行 |
| C-1 | 已修复 | 新增 `OrderPageQuery`，下推 `customerName/status`，并固定 `CREATE_TIME DESC, ORDER_ID DESC` 排序 |
| C-2 | 已修复 | `C15` 新增隐藏 `INVENTORY_MANAGE`；库存读改 `canView`，写改 `canUse`；`/menus` 新增 `capabilities`；前端按隐藏键显隐按钮 |
| M-1 | 已修复 | 授权/菜单缓存失效改为事务提交后执行 |
| M-2 | 部分修复 | refreshToken 增加 `jti`、登出/轮换吊销与刷新时账号状态复检；采用进程内黑名单（未新增 `C16`），多实例部署需换共享存储 |
| M-3 | 已修复 | 求值层对 `ZONE=OPS` 只接受 `SOURCE=ADMIN`，与写入层、启动巡检告警对齐 |
| M-4 | 已修复 | Excel 解析/校验移出事务，`OrderImportWriter` 短事务批量写；`insertBatch` 写入 `VERSION` 与绑定时间，不再用 `NOW()` |
| M-5 | 已修复 | 导出改分页读取并设 20,000 行上限；控制器先生成字节再写响应头，失败可返回 JSON 错误 |
| M-6 | 已修复 | 我的申请/待我审批返回 `PageResult`，前端接入分页；审批 VO 按申请人缓存权限求值，减少重复查询 |
| M-7 | 已修复 | 批量授权预加载菜单与现有授权行，去掉 N×M 次 `selectOne`，并限制 500 个组合 |
| M-8 | 已修复 | `expireDays` 增加 `@NotNull`；审批时对历史空值默认 30 天并夹在 1..365 |
| M-9 | 已修复 | 菜单树校验一次加载全部菜单、沿父链检测环与 ZONE 一致性，去掉逐节点查询 |
| M-10 | 已修复 | 可申请目录下沉到 `AccessCatalogService`；新增 `MenuAdminVO`/`AccessGrantVO`/`AccessApproverVO`，`AdminService#listMenus` 与 `AdminAccessController` 不再返回实体，JSON 字段名保持不变 |
| M-11 | 已修复 | 工作台按 `ORDER/INVENTORY_QUERY/MONITOR_JOB` 权限条件请求，快捷入口同步过滤 |
| M-12 | 已修复 | 切换 LPAR 先 apply 再拉菜单，失败回滚服务器状态并重拉旧菜单 |
| M-13 | 已修复 | 订单/库存/库位编辑弹窗的 `version` 改为只读展示，仍随提交回传 |
| M-15 | 已修复 | 新增 `StartupSecurityGuard`：prod 禁止 fake-mode 与默认 root 密码 |
| M-16 | 已修复 | 监控四类查询限制最近 200 条 |
| m-1 | 已修复 | 匿名菜单过滤 `ENABLED/VISIBLE` |
| m-5 | 已修复 | `expireAt` 解析失败转 400 |
| m-6 | 已修复 | 导出先生成后写响应头，错误不再伪装成文件 |
| m-9 | 已修复 | 删除 `AccessManage` 重复的 `.page-container` 内边距 |
| m-11 | 已修复 | `AccessApproverService` 事务补 `rollbackFor`；删除不存在的审批人/菜单返回 404 |
| m-12 | 已修复 | 删除不存在的审批人/菜单返回 `RECORD_NOT_FOUND` |
| m-15 | 已修复 | 通知控制器魔法错误码改为 `ErrorCode.UNAUTHORIZED` |
| m-4 | 已修复 | `IdBackfillVerifier` 探针在 `finally` 中按标记清理 |
| m-3 | 部分修复 | `X-Trace-Id` 增加长度/字符白名单校验；未引入可信代理配置来校验 XFF |

### 10.3 未实施/延后项

- **M-14 TypeScript 迁移**：按明确要求不做。
- **m-2 前缀查询/复合索引**：把 `LIKE '%x%'` 改成前缀匹配会改变现有搜索语义，需产品确认；本次未改。
- **m-3 XFF 信任链**：需要新增可信代理配置，不能只做字符串校验，延后。
- **m-7 富文本 DOMPurify**：前端已有后端 sanitize 兜底，属纵深防御，延后。
- **m-10 Long 序列化**：全局改为字符串会影响现有前端比较与测试，需逐接口评估，延后。
- **m-13 `isAdmin` 缓存**：收益有限，且与授权变更失效链路耦合，延后。
- **m-14 CSRF Token**：需要前后端同时改造并调整 CORS/Cookie 策略，延后。
- **m-8 大重构**：按原计划延后。

### 10.4 上线前必须补做

1. 在默认 LPAR 执行 `C15`，确认 `INVENTORY_MANAGE` 为 `MENU` 且 `VISIBLE=0`；启动应用确认 `PermissionConsistencyChecker` 通过。
2. 用 `INV1/INV2/ITADMIN/USER1` 验证：库存读、库存写、隐藏按钮、`/menus.capabilities`、刷新令牌吊销。
3. 验证登出后旧 refreshToken 立即失效；多实例部署前把 `TokenRevocationService` 替换为共享存储。
4. 验证订单筛选（`customerName/status`）、导出上限提示、导入失败回滚。
5. 验证我的申请/待我审批翻页与审批后列表刷新。

### 10.5 回归测试与管理接口 VO 化（第二轮）

本轮先补齐 C15、订单筛选、登出吊销的回归测试，再完成 M-10，最后自审。

#### 新增回归测试（19 个）

| 测试类 | 覆盖点 |
|---|---|
| `InventoryPermissionSplitTest` | 库存读 `canView('INVENTORY_QUERY')`、写 `canUse('INVENTORY_MANAGE')` 的注解契约；键已登记；`C15` 使用 `INSERT IGNORE` 且不含删除语句 |
| `MenuPermissionServiceImplTest#hiddenManageKeyReachesCapabilitiesButNotMenuTree` | 隐藏键进 `capabilities`、不进侧边栏菜单树 |
| `MenuPermissionServiceImplTest#anonymousCapabilitiesOnlyContainPublicMenus` | 匿名响应不泄露隐藏键 |
| `OrderServiceImplTest` | `customerName/status` 下推、首尾空格裁剪、固定 `CREATE_TIME DESC, ORDER_ID DESC` 排序；空筛选不拼条件 |
| `TokenRevocationServiceTest` | 吊销生效、过期令牌不落黑名单、清理任务、空 `jti` 忽略 |
| `AuthServiceImplTest` | 已吊销 `jti` 拒绝刷新、刷新轮换吊销旧 `jti`、禁用账号不能续期、登出对损坏令牌幂等 |
| `AdminVoContractTest` | 三个 VO 的 JSON 字段集合与前端读取的字段完全一致 |

实现说明：

- `OrderServiceImplTest` 显式调用 `TableInfoHelper.initTableInfo(...)`，因为 `LambdaQueryWrapper` 依赖 MyBatis 的表信息缓存，纯单测没有容器；
- `AuthServiceImplTest` 用 spy 固定 `existsEnabled`，只验证 refresh 链路本身，避免在单测里模拟 JDBC varargs；
- VO 契约测试断言的是“字段集合相等”而非“包含”，少字段会直接失败；新增字段需要同步改断言，这正是不希望静默漂移的地方。

#### M-10 实施明细

| 项 | 变更 |
|---|---|
| `MenuAdminVO` | 新增，13 个字段，对应 `MenuManage.vue` / `RouteManage.vue` 的读取 |
| `AccessGrantVO` | 新增，14 个字段（含 `expireAt`）；`PermissionManage.vue` 的 `expired` 仍由前端按 `expireAt` 派生 |
| `AccessApproverVO` | 新增，6 个字段，对应 `AccessManage.vue` 审批人表格 |
| `AdminService#listMenus` | 返回 `List<MenuAdminVO>`，实体到 VO 的映射在 Service 内完成 |
| `AdminController#listMenus` | 由 `ApiResponse<Object>` 收敛为 `ApiResponse<List<MenuAdminVO>>` |
| `AdminAccessController#grants/byMenu/approvers` | 返回 VO 列表；Service 内部仍用实体完成求值与写入 |

兼容性：字段名与类型和原实体一致，前端无需改动；`enabled` / `visible` 仍是 `Boolean`，`expireAt` 沿用既有 Jackson 全局配置，行为不变。

#### 自审结论

- 已确认 `module/*/controller` 下不再有直接返回实体的接口（`import ...entity.` 命中的剩余位置都在 Service / Mapper / VO）。
- 遗留取舍：`AccessGrantService#listGrants/grantsByMenu` 仍返回实体，供 `revokeByMenu` 等内部逻辑复用；要彻底让实体不出域需再加一层 `listGrantVOs`，会复制查询逻辑，本批不做。
- `MenuPermissionService#allMenus/findByKey` 继续返回实体（缓存与启动巡检共用），这两个方法不上接口。
- 未执行：数据库迁移实际执行、应用启动巡检、浏览器点击流，与 10.4 一致。
