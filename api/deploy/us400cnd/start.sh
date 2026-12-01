#!/bin/sh
# ===========================================================================
# iOpsDesk API 启动脚本（US400CND / IBM i PASE / QSH）
# 用法：/home/iopsdesk/app/start.sh
# 调用方：env.sh（SBMJOB 提交）或 Service Commander（sc start iopsdesk）
# 说明：本文件是 api/deploy/start.sh 的 US400CND 副本，仅改了 APP_DIR/CONFIG_DIR/LOG_DIR
#       三个路径与提示文案；其余逻辑（环境变量校验、exec java）与原文件一致。
#       所有路径均为 IFS 绝对路径；不依赖当前目录，也不依赖 PATH 里的 java。
# ===========================================================================

# Java 17 显式路径（5770-JV1 选项 20 / OpenJDK 17）。
# 5770-JV1 选项 20 的标准安装路径（装好后应为可执行）：
#   ls -l /QOpenSys/QIBM/ProdData/JavaVM/jdk17/64bit/bin/java  -> -rwxr-xr-x
# 系统自带的 java 版本不确定，务必使用 JAVA_BIN 这个绝对路径调用。
JAVA_HOME=/QOpenSys/QIBM/ProdData/JavaVM/jdk17/64bit
JAVA_BIN=/QOpenSys/QIBM/ProdData/JavaVM/jdk17/64bit/bin/java
export JAVA_HOME JAVA_BIN

# 时区：PASE 环境与 JVM 均固定为上海
TZ=Asia/Shanghai
export TZ

APP_DIR=/home/iopsdesk/app
CONFIG_DIR=/home/iopsdesk/config
LOG_DIR=/home/iopsdesk/logs
JAR="$APP_DIR/iopsdesk-api-0.0.1-SNAPSHOT.jar"

# 1) 创建日志目录（幂等）；应用日志由 Spring Boot 写入此处
if ! mkdir -p "$LOG_DIR"; then
  echo "[start][ERROR] 无法创建日志目录: $LOG_DIR" >&2
  exit 1
fi

# 2) 必填环境变量校验：缺失或为空立即失败，避免带半成品配置启动
if [ -z "${JWT_KEYS:-}" ]; then
  echo "[start][ERROR] 缺少必填环境变量 JWT_KEYS。" >&2
  echo "[start][ERROR] 格式: kid1=b64:<base64secret>,kid2=<32字节以上原文>" >&2
  exit 1
fi
if [ -z "${SPRING_DATASOURCE_PASSWORD:-}" ]; then
  echo "[start][ERROR] 缺少必填环境变量 SPRING_DATASOURCE_PASSWORD。" >&2
  echo "[start][ERROR] 请通过 ADDENVVAR LEVEL(*JOB) 或提交作业的 CPYENVVAR(*YES) 传入。" >&2
  exit 1
fi

# N-02: 控制库账号必须显式注入。路线 A（MySQL）校验 MYSQL_*；
# 路线 B（CONTROL_DB_TYPE=db2）控制库在 AS400，改用 SPRING_DATASOURCE_* 校验（见上方），
# 不应再要求 MYSQL_*，否则"完全没有 MySQL"的正式环境无法启动。
CONTROL_DB_TYPE="${CONTROL_DB_TYPE:-mysql}"
if [ "$CONTROL_DB_TYPE" != "db2" ] && [ "$CONTROL_DB_TYPE" != "DB2" ]; then
  for var in MYSQL_URL MYSQL_USERNAME MYSQL_PASSWORD; do
    eval value=\${$var:-}
    if [ -z "$value" ]; then
      echo "[start][ERROR] 缺少必填环境变量 $var（路线 A 控制库地址/账号必须显式注入）。" >&2
      exit 1
    fi
  done
  if [ "$MYSQL_PASSWORD" = "root" ]; then
    echo "[start][ERROR] MYSQL_PASSWORD 不允许为默认值 root，请使用专用账号。" >&2
    exit 1
  fi
else
  if [ -z "${AS400_HOST:-}" ]; then
    echo "[start][ERROR] 路线 B 控制库在 AS400，必须设置 AS400_HOST。" >&2
    exit 1
  fi
  echo "[start] 控制库方言=db2（AS400），跳过 MYSQL_* 校验"
fi

# 2.1) 生产模式固定值：模拟账号体系必须在生产关闭。
# 即使环境里误设置为 true，应用启动自检（ProductionConfigGuard）也会拒绝启动；
# 这里显式 export 是为了让进程环境本身也能自证，不被外部遗留变量覆盖。
FAKE_MODE=false
export FAKE_MODE
COOKIE_SECURE=true
export COOKIE_SECURE

# 3) jar 文件校验
if [ ! -f "$JAR" ]; then
  echo "[start][ERROR] jar 文件不存在: $JAR" >&2
  exit 1
fi

# JAVA_OPTS 可整体覆盖默认堆参数，例如：
#   JAVA_OPTS="-Xms256m -Xmx768m -Djava.awt.headless=true"
JVM_OPTS="${JAVA_OPTS:--Xms512m -Xmx1024m}"

echo "[start] $(date '+%Y-%m-%d %H:%M:%S') 启动 $JAR"
echo "[start] JAVA_BIN=$JAVA_BIN  TZ=$TZ  profile=ibmi  config=$CONFIG_DIR  FAKE_MODE=$FAKE_MODE"

# 使用 exec 保持 PID 稳定，便于 stop.sh 的 pgrep/kill 与 Service Commander 管理。
# shellcheck disable=SC2086
exec "$JAVA_BIN" $JVM_OPTS \
  -Duser.timezone=Asia/Shanghai \
  -Dspring.profiles.active=ibmi \
  -Dspring.config.additional-location="file:$CONFIG_DIR/" \
  -jar "$JAR"