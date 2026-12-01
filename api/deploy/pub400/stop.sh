#!/bin/sh
# ===========================================================================
# iOpsDesk API 停止脚本（PUB400 / IBM i PASE / QSH）
# 用法：/home/A7RXUZZ/app/stop.sh
# 流程：pgrep -f 找出所有 JVM -> SIGTERM 优雅停机 -> 最多等待 30 秒 -> SIGKILL
# 说明：本文件是 api/deploy/stop.sh 的 PUB400 副本，差异只有两处：
#   1) 开头显式设置 PATH：SBMJOB 提交的批作业默认 PATH 往往不含 /QOpenSys/usr/bin，
#      否则 pgrep 找不到进程、脚本"假成功"（退出码 0 但 java 还在跑）；
#   2) pgrep 不存在时回退到 ps -ef | grep：PUB400 上若没有 procps 包也能停掉。
# jar 文件名不能改：受 pom.xml 的 finalName 约束。
# ===========================================================================

PATH=/QOpenSys/usr/bin:/QOpenSys/pkgs/bin:$PATH
export PATH

JAR_PATTERN='iopsdesk-api-0.0.1-SNAPSHOT.jar'
MAX_WAIT=30

# 找出所有运行该 jar 的 JVM；排除本脚本自身与 grep 进程
find_pids() {
  if command -v pgrep >/dev/null 2>&1; then
    pgrep -f "$JAR_PATTERN" 2>/dev/null | grep -vx "$$"
    return 0
  fi
  # 回退路径：ps -ef 的第 2 列是 PID（PASE 的格式：UID PID PPID C STIME TTY TIME CMD）
  ps -ef 2>/dev/null | grep -F "$JAR_PATTERN" | grep -v grep | grep -v "$$" | awk '{print $2}'
}

PIDS=$(find_pids || true)

if [ -z "$PIDS" ]; then
  echo "[stop] 未发现运行中的 iOpsDesk 进程（$JAR_PATTERN），无需停止。"
  exit 0
fi

echo "[stop] 发现进程 PID:$PIDS，发送 SIGTERM，请求优雅停机（最多等待 ${MAX_WAIT} 秒）..."
for pid in $PIDS; do
  if kill -TERM "$pid" 2>/dev/null; then
    echo "[stop] 已向进程 $pid 发送 SIGTERM"
  else
    echo "[stop] 进程 $pid 已退出或无权发送信号" >&2
  fi
done

i=0
while [ "$i" -lt "$MAX_WAIT" ]; do
  ALIVE=""
  for pid in $PIDS; do
    if kill -0 "$pid" 2>/dev/null; then
      ALIVE="$ALIVE $pid"
    fi
  done
  if [ -z "$ALIVE" ]; then
    echo "[stop] 所有进程已在 ${i} 秒内优雅退出。"
    exit 0
  fi
  i=$((i + 1))
  sleep 1
done

echo "[stop] 等待 ${MAX_WAIT} 秒后仍存活的进程:$ALIVE，发送 SIGKILL 强制结束。"
for pid in $PIDS; do
  if kill -0 "$pid" 2>/dev/null; then
    if kill -9 "$pid" 2>/dev/null; then
      echo "[stop] 已强制结束进程 $pid"
    fi
  fi
done

# 最后确认一次
sleep 1
LEFT=""
for pid in $PIDS; do
  if kill -0 "$pid" 2>/dev/null; then
    LEFT="$LEFT $pid"
  fi
done
if [ -n "$LEFT" ]; then
  echo "[stop][ERROR] 以下进程仍存活，请人工检查:$LEFT" >&2
  exit 1
fi

echo "[stop] iOpsDesk 已完全停止。"
exit 0