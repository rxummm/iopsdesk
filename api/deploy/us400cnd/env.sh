#!/bin/sh
# ===========================================================================
# iOpsDesk —— US400CND 启动包装脚本（ibmi profile + Db2 控制库/业务库）
#
# 部署位置：/home/iopsdesk/app/env.sh
# 提交方式：SBMJOB CMD(CALL PGM(QP2SHELL2) PARM('/home/iopsdesk/app/env.sh')) +
#                  JOB(IOPSDESK) JOBQ(QUSRNOMAX) +
#                  ALWMLTTHD(*YES)
#
# 说明：本脚本只负责注入环境变量，最后 exec start.sh（start.sh 再 exec java）。
#       PID 全程保持不变，stop.sh 的 pgrep -f jar 才能可靠命中。
# 注意：本文件含密码，上传后务必 chmod 700，且不要提交进 Git。
# ===========================================================================

# ---- 必填：JWT 签名密钥（每把至少 32 字节）----
# 生成方式：openssl rand -base64 32   ->  k1=b64:<该输出>
# 轮换时新增 kid2，把 JWT_ACTIVE_KID 指到新 kid 即可，旧 kid 保留用于验证存量令牌。
export JWT_KEYS='k1=b64:REPLACE_WITH_32_BYTE_BASE64'
export JWT_ACTIVE_KID='k1'

# ---- 必填：AS400 连接账号（同时用于 JTOpen Signon 与 JDBC 连接）----
# 必须是 4 台 LPAR 上都存在、且密码相同的 profile；否则切换 LPAR 后 Signon 失败。
export SPRING_DATASOURCE_USERNAME='IOPSDESK'
export SPRING_DATASOURCE_PASSWORD='REPLACE_WITH_YOUR_PASSWORD'

# ---- 控制库：US400CND 本机 Db2，库名 IOPSDESK（与 CRTLIB 一致；写错报 SQL0204 *LIB not found）----
# AS400_HOST 用来填充 CONTROL_DB_URL_TEMPLATE 里的 %s；本机就是 localhost。
export CONTROL_DB_TYPE='db2'
export AS400_HOST='localhost'
export CONTROL_DB_URL_TEMPLATE='jdbc:as400://%s;libraries=IOPSDESK;naming=sql;date format=iso;time format=iso;translate binary=true;prompt=false'

# ---- 业务库：4 台真实 LPAR，各建一个连接池 ----
# AS400_SERVER_HOSTS 必须 4 台全部填写：真实模式下缺一个映射，启动即失败（As400Servers.init）。
# 本机 LPAR 用 localhost；其余三台填实际主机名或 IP（DNS 能解析，或写 IP）。
export AS400_SERVERS='US400CND,US400CNA,US400HK,US400HKD'
export AS400_DEFAULT_SERVER='US400CND'
export AS400_SERVER_HOSTS='US400CND=localhost,US400CNA=REPLACE_WITH_US400CNA_HOST,US400HK=REPLACE_WITH_US400HK_HOST,US400HKD=REPLACE_WITH_US400HKD_HOST'
export AS400_URL_TEMPLATE='jdbc:as400://%s;libraries=IOPSDESK;naming=sql;date format=iso;time format=iso;translate binary=true;prompt=false'

# ---- CORS：不能含 localhost / 127.x / *，否则 ProductionConfigGuard 拒绝启动 ----
# 必须写真实前端域名（scheme + host + port，不带路径、不带末尾斜杠）。
export CORS_ALLOWED_ORIGINS='https://REPLACE_WITH_REAL_FRONTEND_HOST'

# ---- 生产固定值（start.sh 也会强制 export，这里写出来便于进程环境自证）----
export FAKE_MODE='false'
export COOKIE_SECURE='true'

# ---- 建表由 DBA 手工执行 db/ibmi/01|02|03.sql ----
# Db2 上没有 MySQL 的 GET_LOCK()，迁移 Runner 会失败，必须关闭。
export DB_MIGRATION_ENABLED='false'

# ---- 运行参数 ----
export TZ='Asia/Shanghai'
# headless 避免 PDFBox 在无 X11 环境初始化 AWT 出错；生产机器按内存给堆。
export JAVA_OPTS='-Xms512m -Xmx1024m -Djava.awt.headless=true'
# application-ibmi.yml 里 com.iopsdesk 的日志级别，排查时可临时改 INFO
export APP_LOG_LEVEL='INFO'

exec /home/iopsdesk/app/start.sh
