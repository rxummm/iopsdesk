#!/bin/sh
# ===========================================================================
# iOpsDesk API 健康检查脚本（PUB400 / IBM i PASE / QSH）
# 用法：/home/A7RXUZZ/app/check.sh
# 判定标准：HTTP 200 且响应体含 "status":"UP"；退出码 0=健康，1=不健康
# 说明：本文件是 api/deploy/check.sh 的 PUB400 副本，差异有两处：
#   1) 开头显式设置 PATH：curl 一般来自 yum 包（/QOpenSys/pkgs/bin/curl），
#      SBMJOB 作业的默认 PATH 不含它；
#   2) 没有 curl 时回退到 nc -z 端口探针：PUB400 上未装 curl 也能做启动验证。
#      注意端口探针只能证明"端口在监听"，不能证明 Spring 上下文已就绪，
#      启动初期（Tomcat 已起但依赖未初始化）会误判为健康，仅作降级手段。
# ===========================================================================

PATH=/QOpenSys/pkgs/bin:/QOpenSys/usr/bin:$PATH
export PATH

HEALTH_URL="http://localhost:8880/actuator/health"
HEALTH_PORT="8880"
TIMEOUT=5

if command -v curl >/dev/null 2>&1; then
  # -f 让 4xx/5xx 直接返回失败；-s 静默；--max-time 防止挂死
  RESPONSE=$(curl -sf --max-time "$TIMEOUT" "$HEALTH_URL" 2>/dev/null)
  HTTP_STATUS=$?

  if [ "$HTTP_STATUS" -ne 0 ] || [ -z "$RESPONSE" ]; then
    echo "[check][FAIL] 健康检查请求失败: $HEALTH_URL (curl exit=$HTTP_STATUS)" >&2
    exit 1
  fi

  # 响应形如 {"status":"UP"}；同时兼容带空格的 JSON 与仅包含 UP 的情况
  if echo "$RESPONSE" | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"' || echo "$RESPONSE" | grep -qw 'UP'; then
    echo "[check][OK] $HEALTH_URL -> $RESPONSE"
    exit 0
  fi

  echo "[check][FAIL] 应用状态不是 UP: $HEALTH_URL -> $RESPONSE" >&2
  exit 1
fi

if command -v nc >/dev/null 2>&1; then
  if nc -z localhost "$HEALTH_PORT" >/dev/null 2>&1; then
    echo "[check][OK-DEGRADED] 未找到 curl，仅确认端口 $HEALTH_PORT 在监听（未校验 /actuator/health 内容）"
    exit 0
  fi
  echo "[check][FAIL] 端口 $HEALTH_PORT 未监听" >&2
  exit 1
fi

echo "[check][FAIL] 既没有 curl 也没有 nc，无法做健康检查；请安装 curl（/QOpenSys/pkgs/bin/yum install curl）" >&2
exit 1