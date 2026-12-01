#!/bin/sh
# ===========================================================================
# iOpsDesk —— PUB400 启动包装脚本（路线 A：ibmi profile + Db2 控制库）
#
# 部署位置：/home/A7RXUZZ/app/env.sh
# 提交方式：SBMJOB CMD(CALL PGM(QP2SHELL2) PARM('/home/A7RXUZZ/app/env.sh')) +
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
export SPRING_DATASOURCE_USERNAME='A7RXUZZ'
export SPRING_DATASOURCE_PASSWORD='REPLACE_WITH_YOUR_PASSWORD'

# ---- 控制库：PUB400 本机 Db2，库名 A7RXUZZ1（PUB400 分配的实际库名；写错会报 SQL0204 *LIB not found）----
# AS400_HOST 用来填充 CONTROL_DB_URL_TEMPLATE 里的 %s；PUB400 上就是本机。
export CONTROL_DB_TYPE='db2'
export AS400_HOST='localhost'
export CONTROL_DB_URL_TEMPLATE='jdbc:as400://%s;libraries=A7RXUZZ1;naming=sql;date format=iso;time format=iso;translate binary=true;prompt=false'

# ---- 业务库：单 LPAR（PUB400 只有一个分区）----
# AS400_URL_TEMPLATE 必须带 libraries=A7RXUZZ1，否则表名解析不到库，启动巡检会失败。
export AS400_SERVERS='US400CND'
export AS400_DEFAULT_SERVER='US400CND'
export AS400_SERVER_HOSTS='US400CND=localhost'
export AS400_URL_TEMPLATE='jdbc:as400://%s;libraries=A7RXUZZ1;naming=sql;date format=iso;time format=iso;translate binary=true;prompt=false'

# ---- CORS：不能含 localhost / 127.x / *，否则 ProductionConfigGuard 拒绝启动 ----
# 必须写真实前端域名（scheme + host + port，不带路径、不带末尾斜杠）。
export CORS_ALLOWED_ORIGINS='https://REPLACE_WITH_REAL_FRONTEND_HOST'

# ---- 生产固定值（start.sh 也会强制 export，这里写出来便于进程环境自证）----
export FAKE_MODE='false'
export COOKIE_SECURE='true'

# ---- 建表由 DBA 手工执行 db/ibmi/01|02|03.sql ----
# Db2 上没有 MySQL 的 GET_LOCK()，迁移 Runner 会失败，必须关闭。
export DB_MIGRATION_ENABLED='false'

# ---- StartupSecurityGuard 在 ibmi profile 下无条件校验 MYSQL_*（即使控制库是 Db2）----
# 这三个值只是为了让启动自检通过，Db2 路线下不会被真正使用；密码不能是 root。
export MYSQL_URL='jdbc:mysql://localhost:3306'
export MYSQL_USERNAME='iopsdesk_placeholder'
export MYSQL_PASSWORD='placeholder-not-root'

# ---- 运行参数 ----
export TZ='Asia/Shanghai'
# PUB400 有内存/存储配额，堆不要开太大；headless 避免 PDFBox 在无 X11 环境初始化 AWT 出错。
export JAVA_OPTS='-Xms256m -Xmx768m -Djava.awt.headless=true'
# application-ibmi.yml 里 com.iopsdesk 的日志级别，排查时可临时改 INFO
export APP_LOG_LEVEL='INFO'

exec /home/A7RXUZZ/app/start.sh