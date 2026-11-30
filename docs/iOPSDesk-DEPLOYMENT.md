# iOpsDesk IBM i（AS/400）部署指南

本文描述 Spring Boot 3 后端（fat jar）+ Vue 前端（dist 静态资源）在 IBM i 上的完整部署流程。
所有脚本位于 `api/deploy/`，前端产物位于 `web/dist/`。

---

## 1. 部署总览

| 项目 | 位置 / 值 |
| --- | --- |
| 后端 jar | `/home/iopsdesk/app/iopsdesk-api-0.0.1-SNAPSHOT.jar` |
| 后端配置 | `/home/iopsdesk/config/application-ibmi.yml` |
| 后端日志 | `/home/iopsdesk/logs/` |
| 后端端口 | `8880`（健康检查 `http://localhost:8880/actuator/health`） |
| 前端静态资源 | `/www/iopsdesk/htdocs/` |
| HTTP Server | IBM HTTP Server for i（DG1，Apache 2.4），端口 `80` |
| API 反向代理 | `/api` → `http://localhost:8880/api` |
| Service Commander 服务名 | `iopsdesk` |

请求链路：浏览器 `http://<主机>/` → IHS 端口 80（静态资源 + SPA 回退）→ `/api` 反向代理 → Spring Boot 8880 → DB2 for i / AS400 接口。

---

## 2. 前置条件

1. **Java 17**：优先使用 **5770-JV1 选项 20**（IBM i Java 17 64-bit）。启动脚本显式使用
   `/QOpenSys/QIBM/ProdData/JavaVM/jdk17/64bit/bin/java`，**不要依赖系统 `java`**（版本可能过旧或为 32 位）。
   也可用 PASE OpenJDK 17，但必须修改 `start.sh` 中的 `JAVA_BIN` 绝对路径。
2. **PASE 开源工具**：`curl`、`coreutils-gnu`、Service Commander（`yum install service-commander`，命令 `sc`）。
   检查：`which curl sc pgrep`。
3. **IBM HTTP Server**（DG1）实例，确认已加载 `proxy`、`proxy_http`、`rewrite`、`headers`、`expires` 模块。
4. **数据库**：DB2 for i 库与具备建表权限的用户；JDBC 驱动随 Spring Boot 依赖打包在 jar 中。
5. 部署用户（示例 `IOPSDESK`）对 `/home/iopsdesk`、`/www/iopsdesk` 有读写权限。

---

## 3. 构建产物

在开发机执行：

```bash
# 后端 fat jar
mvn -f api/pom.xml clean package -DskipTests
# 产物：api/target/iopsdesk-api-0.0.1-SNAPSHOT.jar

# 前端静态资源
cd web
npm ci
npm run build
# 产物：web/dist/
```

---

## 4. 上传文件到 IBM i（FTP / SCP）

### SCP（推荐）

```bash
scp api/target/iopsdesk-api-0.0.1-SNAPSHOT.jar iopsdesk@<ibmi-host>:/home/iopsdesk/app/
scp api/deploy/start.sh api/deploy/stop.sh api/deploy/check.sh \
    api/deploy/service-commander.yml iopsdesk@<ibmi-host>:/home/iopsdesk/app/
scp api/deploy/httpd.conf iopsdesk@<ibmi-host>:/www/iopsdesk/conf/
scp -r web/dist/. iopsdesk@<ibmi-host>:/www/iopsdesk/htdocs/
```

### FTP（传统方式）

```text
ftp> bin                       # 必须二进制模式，jar 不能用 ASCII 传
ftp> lcd api/target
ftp> cd /home/iopsdesk/app
ftp> put iopsdesk-api-0.0.1-SNAPSHOT.jar
ftp> lcd ../deploy
ftp> put start.sh
ftp> put stop.sh
ftp> put check.sh
ftp> put service-commander.yml
ftp> lcd ../../web/dist
ftp> cd /www/iopsdesk/htdocs
ftp> mput *                    # 前端资源按二进制上传
```

> **注意**：Shell 脚本必须是 LF 行结尾。若 FTP 以 ASCII 模式上传导致带上 `^M`，在 IBM i 上执行
> `sed -i 's/\r$//' /home/iopsdesk/app/*.sh` 修复，否则 `/bin/sh` 会报语法错误。

---

## 5. 创建目录与权限

在 QSH / SSH 中执行：

```sh
mkdir -p /home/iopsdesk/app /home/iopsdesk/config /home/iopsdesk/logs
mkdir -p /www/iopsdesk/htdocs /www/iopsdesk/logs
chmod 755 /home/iopsdesk /home/iopsdesk/app /home/iopsdesk/logs /www/iopsdesk
chmod 700 /home/iopsdesk/config
chmod 755 /home/iopsdesk/app/*.sh
chown -R iopsdesk /home/iopsdesk /www/iopsdesk
```

也可用 CL 创建 IFS 目录：`CRTDIR DIR('/home/iopsdesk/config')`，其余目录同理。

将 `application-ibmi.yml` 放到 `/home/iopsdesk/config/application-ibmi.yml`。`start.sh` 通过
`-Dspring.config.additional-location=file:/home/iopsdesk/config/` 显式加载该目录，
配置文件内容按项目实际数据源 / AS400 参数填写，**密码不要写进文件**，由环境变量注入。

---

## 6. 设置环境变量

在 CL 中执行（`*SYS` 级别对所有作业生效，需相应权限）：

```text
ADDENVVAR ENVVAR(JWT_KEYS) VALUE('kid1=b64:base64secret,kid2=raw-secret-at-least-32-bytes') LEVEL(*SYS) REPLACE(*YES)
ADDENVVAR ENVVAR(SPRING_DATASOURCE_PASSWORD) VALUE('数据库密码') LEVEL(*SYS) REPLACE(*YES)
ADDENVVAR ENVVAR(AS400_HOST) VALUE('ibmi-host') LEVEL(*SYS) REPLACE(*YES)
ADDENVVAR ENVVAR(AS400A_URL) VALUE('http://as400a.example.com/...') LEVEL(*SYS) REPLACE(*YES)
ADDENVVAR ENVVAR(AS400B_URL) VALUE('http://as400b.example.com/...') LEVEL(*SYS) REPLACE(*YES)
ADDENVVAR ENVVAR(TZ) VALUE('Asia/Shanghai') LEVEL(*SYS) REPLACE(*YES)
```

变量说明：

- `JWT_KEYS`：签名密钥，**格式固定为 `kid1=b64:base64secret,kid2=raw-secret-at-least-32-bytes`**（多个 kid 用逗号分隔，kid 与密钥用 `=` 分隔；`b64:` 前缀表示后面是 base64，否则按 UTF-8 原文，长度至少 32 字节）。
  `start.sh` 会校验它非空，缺失立即退出。
- `SPRING_DATASOURCE_PASSWORD`：数据库密码，`start.sh` 同样强校验非空；不要硬编码在 yml 或脚本中。
- `AS400_HOST`、`AS400A_URL`、`AS400B_URL`：AS400 主机与 A/B 两端接口地址，按实际环境填写。
- `TZ`：`Asia/Shanghai`。`start.sh` 额外设置 `-Duser.timezone=Asia/Shanghai`，两者保持一致。

> 安全建议：*SYS 级环境变量会出现在作业环境中，请使用受限用户并控制 `WRKENVVAR` 查看权限；
> 也可只在提交作业的 CL 中用 `ADDENVVAR ... LEVEL(*JOB)` 设置，并依靠 `SBMJOB ... CPYENVVAR(*YES)` 传递。

### 6.1 登录限流与真实客户端 IP（反向代理必读）

登录接口的 IP 限流（默认每 IP 60 次/分钟；同一 IP 失败 10 次/分钟触发 429）需要**真实客户端地址**，
而生产请求是经 IHS 转发的（见第 1 节请求链路）。两种口径只能选一种：

| 部署形态 | `client-ip-source` | `trusted-proxies` | 行为 |
| --- | --- | --- | --- |
| 直连 / 本地开发 | `remote-addr`（默认） | 留空 | 只信 TCP 来源地址，`X-Forwarded-For` 一律忽略 |
| IHS 反向代理（标准部署） | `forwarded-header` | `127.0.0.1/32` | 取 XFF 中「从右往左第一个不在可信名单里」的地址 |
| IHS 在另一台主机 | `forwarded-header` | IHS 的 IP / CIDR | 同上，用环境变量覆盖可信代理 |

仓库里的 `application-ibmi.yml` 已默认 `client-ip-source: forwarded-header` + `trusted-proxies: 127.0.0.1/32`，
只有 IHS 与服务不在同一台机器时才需要额外设置：

```text
ADDENVVAR ENVVAR(LOGIN_RATE_LIMIT_TRUSTED_PROXIES) VALUE('10.10.20.15/32') LEVEL(*JOB) REPLACE(*YES)
```

要点：

- **不要**在 `forwarded-header` 模式下留空 `trusted-proxies`：应用会直接启动失败。这是有意的——
  “信任所有来源”等于允许任何客户端自己写 `X-Forwarded-For` 绕过限流。
- 可信名单只填**会转发并追加 XFF 的代理地址**；IHS 默认由 `mod_proxy_http` 追加来源地址，
  若前面还有一层负载均衡，把它的地址也加进名单。
- 启动日志会打印当前口径与阈值：`remote-addr` 模式打印 WARN 提示代理风险，
  `forwarded-header` 模式打印 INFO 与可信名单。
- 如果配成 `remote-addr` 却实际跑在代理后面，表现为“全站共用一个 IP 的额度”：同一来源
  连续成功登录达到 `proxy-suspect-threshold`（默认 10 次）时，日志会打一条 ERROR 明确提示改配置。

### 6.2 生产启动自检（配置不对就起不来）

`ibmi` profile 启动时会校验三项，任一不合规**直接拒绝启动**，并在日志里一次列出全部问题：

| 配置项 | 要求 | 环境变量 |
| --- | --- | --- |
| `app.fake-mode` | 必须 `false`（否则用 MySQL 的 `FAKE_USER` 校验密码） | `FAKE_MODE=false`（`start.sh` 已固定） |
| `app.cookie.secure` | 必须 `true` | `COOKIE_SECURE=true`（`start.sh` 已固定） |
| `app.cors.allowed-origins` | 不得含 localhost / 127.x / `*` | `CORS_ALLOWED_ORIGINS=https://<真实域名>` |

另外两个与本轮相关的默认值：

- Excel 导入行数上限：`ORDER_IMPORT_MAX_ROWS`（默认 5000），超出直接 400，不会写库；
- 强制下线（会话管理）走控制库 `USER_TOKEN_VERSION`，各节点生效延迟 ≤ `app.auth.token-version.cache-seconds`（默认 10 秒）。

### 6.3 通知实时通道（SSE）与反向代理

未读徽标通过 `GET /api/v1/notifications/stream`（SSE）推送，前端仅在登录后订阅，断线后指数退避重建，
连续失败会叠加 60 秒轮询兜底。IHS 侧需要注意两点：

- **不要缓冲响应**：`mod_proxy` 默认可能攒包，导致事件到达延迟。对应配置项加上 `flushpackets=on`
  （或对该路径 `SetEnv proxy-sendchunked 1`），并确认没有开启 `mod_deflate` 对 `text/event-stream` 压缩。
- **连接由服务端心跳保活**：心跳间隔由 `app.notification.heartbeat-ms`（默认 25 秒）控制，
  反向代理的空闲超时必须大于它（常见默认值 60 秒，无需改动）。

已知边界：SSE 连接是进程内状态，多实例部署时只推给同节点的连接；其他节点的用户最迟在下一次
打开通知面板或刷新页面时看到更新。需要跨节点实时推送时，后续可加控制库轮询或消息总线。

---

## 7. 数据库迁移

应用**启动时自动执行 migrate**（仅当 `DB_MIGRATION_ENABLED=true`，默认），依据 `SCHEMA_VERSION`
判断是否需要执行迁移脚本：

- **fake-mode / MySQL 环境**：首次启动会自动建表，无需手工跑 DDL；启动后查看
  `/home/iopsdesk/logs/` 中的迁移日志与 `http://localhost:8880/actuator/health` 返回 `UP`
  即表示迁移与启动成功。多实例并发启动由控制库 `GET_LOCK` 互斥（`app.migration.lock-seconds`，默认 60 秒）。
- **真实 AS/400 上线**：必须设 `DB_MIGRATION_ENABLED=false`，迁移脚本不会执行。
  Db2 for i 版 DDL 与种子数据见 `api/src/main/resources/db/ibmi/`（`README.md` 说明执行顺序），
  由 DBA 在每台 LPAR 的 library 上手工执行；详见 `AS400上线部署操作手册.md` §0/§4.2。
- 升级前先备份目标库；首次迁移期间**只启动一个实例**，避免并发建表冲突。
- 迁移失败时应用会启动失败，检查数据库用户权限与 `SCHEMA_VERSION` 记录后重新启动。

---

## 8. 注册 Service Commander 服务

将 `service-commander.yml` 复制为服务定义文件（服务名即文件名 `iopsdesk`）：

```sh
mkdir -p ~/.sc/services
cp /home/iopsdesk/app/service-commander.yml ~/.sc/services/iopsdesk.yml
/QOpenSys/pkgs/bin/sc list
/QOpenSys/pkgs/bin/sc info iopsdesk
```

常用命令：

```sh
/QOpenSys/pkgs/bin/sc start iopsdesk   # 启动：执行 start.sh
/QOpenSys/pkgs/bin/sc stop  iopsdesk   # 停止：执行 stop.sh
/QOpenSys/pkgs/bin/sc check iopsdesk   # 检查：探测 8880 端口（HTTP 探针用 check.sh）
```

Service Commander 通过端口 / 作业名判断服务存活，本身**不内置常驻看护进程**；
健康检查失败后的自动重启由下述监控作业实现。

---

## 9. 启动应用

### 方式 A：直接提交 start.sh（不依赖 Service Commander 时使用）

```text
SBMJOB CMD(QSH CMD('/home/iopsdesk/app/start.sh')) CPYENVVAR(*YES) ALWMLTTHD(*YES)
```

- `CPYENVVAR(*YES)`：把当前作业的环境变量（`JWT_KEYS`、数据库密码、`AS400*` 等）复制到批处理作业。
- `ALWMLTTHD(*YES)`：允许多线程，JVM 必需。

### 方式 B（推荐）：由 Service Commander 监管，在提交的作业里启动

**Service Commander 是实际监管者，生产环境推荐本方式**，这样 `sc check/stop/restart` 的状态与服务一致：

```text
SBMJOB CMD(QSH CMD('/QOpenSys/pkgs/bin/sc start iopsdesk')) CPYENVVAR(*YES) ALWMLTTHD(*YES)
```

> 两种方式二选一，切勿同时执行，否则会启动两个 JVM 抢占 8880 端口。
> 交互式 SSH 会话里直接运行 `sc start iopsdesk` 也可以，但会话断开后进程可能随之结束；
> 用 `SBMJOB` 提交才能保证常驻。

启动后验证：

```sh
/home/iopsdesk/app/check.sh
curl -i http://localhost:8880/actuator/health
# 期望 HTTP/1.1 200 且 {"status":"UP"}
```

---

## 10. 健康检查与自动重启

`check.sh` 使用 `curl -sf http://localhost:8880/actuator/health`：HTTP 非 200 或响应不含 `UP`
即退出码 1，供 Service Commander 监控作业判断。

提交常驻监控作业（健康检查失败自动执行 `sc start iopsdesk`）：

```text
SBMJOB CMD(CALL PGM(QP2SHELL2) PARM('/QOpenSys/usr/bin/sh' '-c' 'while :; do sleep 30; /home/iopsdesk/app/check.sh >/dev/null 2>&1 || /QOpenSys/pkgs/bin/sc start iopsdesk >/dev/null 2>&1; done')) JOB(IOPSDMON) JOBD(*USRPRF) JOBQ(QUSRNOMAX) CPYENVVAR(*YES) ALWMLTTHD(*YES)
```

停用自动重启时，先用 `WRKACTJOB JOB(IOPSDMON)` 结束监控作业，否则 `sc stop` 后服务会被立即拉起。

---

## 11. 停止应用（优雅停机）

```sh
/QOpenSys/pkgs/bin/sc stop iopsdesk
# 或直接：/home/iopsdesk/app/stop.sh
```

`stop.sh` 使用 `pgrep -f 'iopsdesk-api-0.0.1-SNAPSHOT.jar'` 找出所有 JVM（支持多个 PID），
先发送 `SIGTERM` 让 Spring Boot 完成在途请求与连接池关闭，**最多等待 30 秒**；
超时仍存活才发送 `SIGKILL (-9)` 强制结束，并打印每一步动作。
避免直接使用 `kill -9`，以免事务中断或数据不一致。

---

## 12. 前端部署与 HTTP Server

1. 执行 `npm run build`，将 `web/dist/` 全部内容上传到 `/www/iopsdesk/htdocs/`（可先清空旧目录，注意保留新 `index.html`）。
2. 将 `api/deploy/httpd.conf` 内容并入 IHS 实例配置（例如 `/www/iopsdesk/conf/httpd.conf`）。该片段包含：
   - `Listen 80`、`ServerName`、`DocumentRoot /www/iopsdesk/htdocs`；
   - `<Directory>` 中 `AllowOverride None` + `Require all granted`（Apache 2.4 必须显式授权）；
   - `ProxyPass /api http://localhost:8880/api` 与 `ProxyPassReverse` 同值；
   - Vue history 模式回退：`RewriteEngine On` + `RewriteCond %{REQUEST_FILENAME} !-f` / `!-d` + `RewriteRule ^ /index.html [L]`，并排除 `/api`；
   - `index.html` 禁用缓存，带指纹的 `assets/*` 长缓存（immutable）。
3. 启动 / 刷新 IHS：

```text
ENDTCPSVR SERVER(*HTTP) HTTPSVR(IOPSDESK)
STRTCPSVR SERVER(*HTTP) HTTPSVR(IOPSDESK)
```

4. 验证：

```sh
curl -I http://localhost/                       # 首页 200
curl -i http://localhost/health                  # 经代理返回 {"status":"UP"}（仓库 httpd.conf 已配置）
curl -i http://localhost/some/spa/route         # 回退到 index.html
```

---

## 13. 运维注意事项

- **QMAXSIGN**：这是 IBM i **系统级**的连续登录失败锁定机制，应用层锁定/解锁**不能绕过**它。
  若用户输入错误密码达到 QMAXSIGN 阈值，用户会被系统挂起，应用里的账户解锁逻辑无效，
  需管理员用 `CHGUSRPRF USRPRF(xxx) STATUS(*ENABLED)` 恢复，并按需调整 `QMAXSIGN` 系统值。
  应用层的失败次数限制只能作为补充，不能替代系统策略。
- **QSQSRVR 连接数**：DB2 for i 通过 `QSQSRVR` 作业处理远端连接，并发上限受系统资源与子系统配置约束。
  用 `WRKACTJOB SBS(QSYSWRK) JOB(QSQSRVR)` 观察；应用连接池（HikariCP `maximum-pool-size`）
  应小于该上限，避免连接等待 / 超时。如需调整由系统管理员处理，同时检查应用是否泄漏连接。
- **JVM 内存**：默认 `-Xms512m -Xmx1024m`，可通过 `JAVA_OPTS` 覆盖（例如 `JAVA_OPTS="-Xms1g -Xmx2g"`）。
- **时区**：`TZ=Asia/Shanghai` 与 `-Duser.timezone=Asia/Shanghai` 必须一致，否则时间序列会出现 8 小时偏差。
- **日志轮转**：`/home/iopsdesk/logs/` 与 `/www/iopsdesk/logs/` 建议配置定期清理，避免填满 IFS。
- **禁止双实例**：启动前用 `pgrep -f iopsdesk-api-0.0.1-SNAPSHOT.jar` 或 `sc check iopsdesk` 确认没有残留进程。

---

## 14. 本地开发

后端（在项目根目录执行，按需填写环境变量）：

```bash
export JWT_KEYS='kid1=b64:base64secret,kid2=raw-secret-at-least-32-bytes'
export SPRING_DATASOURCE_PASSWORD='本地数据库密码'
export AS400_HOST='localhost'
export AS400A_URL='http://localhost:9001/...'
export AS400B_URL='http://localhost:9002/...'
export TZ='Asia/Shanghai'

mvn -f api/pom.xml spring-boot:run -Dspring-boot.run.profiles=dev
# 后端 http://localhost:8880 ，健康检查 http://localhost:8880/actuator/health
```

Windows PowerShell 对应写法：

```powershell
$env:JWT_KEYS='kid1=b64:base64secret,kid2=raw-secret-at-least-32-bytes'
$env:SPRING_DATASOURCE_PASSWORD='本地数据库密码'
$env:TZ='Asia/Shanghai'
mvn -f api/pom.xml spring-boot:run -Dspring-boot.run.profiles=dev
```

前端（另开终端）：

```bash
cd web
npm install
npm run dev
```

开发模式下前端 dev server 会把 `/api` 代理到本地 `localhost:8880`；与 IBM i 上 IHS 的 `ProxyPass` 行为一致。

---

## 15. 常见问题排查

| 现象 | 排查方向 |
| --- | --- |
| `start.sh` 立即退出 | 查看标准错误：`JWT_KEYS` / `SPRING_DATASOURCE_PASSWORD` 必填；路线 A 还需 `MYSQL_URL/USERNAME/PASSWORD`（非 root）；路线 B（`CONTROL_DB_TYPE=db2`）改校验 `AS400_HOST`，不再要求 `MYSQL_*`；jar 路径是否正确。 |
| `java: not found` | 确认使用 `JAVA_BIN` 绝对路径，且 5770-JV1 选项 20 已安装。 |
| 端口 8880 被占用 | `pgrep -f iopsdesk-api-0.0.1-SNAPSHOT.jar`、`netstat` 检查残留进程，先执行 `stop.sh`。 |
| `/actuator/health` 非 UP | 检查数据源、AS400 接口连通性、`application-ibmi.yml` 配置与迁移日志。 |
| 前端刷新子路由 404 | 确认 `httpd.conf` 的 `RewriteRule ^ /index.html [L]` 已生效并重启了 IHS。 |
| `/api` 返回 404/502 | 确认 `ProxyPass` 已加载 `mod_proxy`/`mod_proxy_http`，后端 8880 正常。 |
| 外部 `/api/actuator/health` 404 | 后端 actuator 路径是 `/actuator/health`；对外统一用 `httpd.conf` 已配置的 `/health`。 |
| 用户被锁定 | QMAXSIGN 系统级锁定，需 `CHGUSRPRF ... STATUS(*ENABLED)`，应用层无法解锁。 |
