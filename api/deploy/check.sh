#!/bin/sh
# ===========================================================================
# iOpsDesk API 健康检查脚本（供 Service Commander / 监控作业调用）
# 判定标准：curl -sf 得到 HTTP 200 且响应体包含 "status":"UP"（至少包含 UP）
# 退出码：0 = 健康；1 = 不健康（Service Commander 可据此触发自动重启）
# ===========================================================================

HEALTH_URL="http://localhost:8880/actuator/health"
TIMEOUT=5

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
