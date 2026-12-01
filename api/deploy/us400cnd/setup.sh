#!/bin/sh
# ===========================================================================
# iOpsDesk —— US400CND 上传后一次性收尾脚本
#
# 部署位置：/home/iopsdesk/app/setup.sh
# 用法：sh /home/iopsdesk/app/setup.sh
#
# 作用（替代《US400CND部署操作手册》§6.3 的逐条手工命令）：
#   1) 补全 PATH —— SBMJOB 提交的作业默认 PATH 不含 /QOpenSys/usr/bin；
#   2) 目录就位（app / config / logs，幂等）；
#   3) 去掉 Windows CRLF —— ACS IFS 与 FTP 上传都可能带上 CR，
#      带 CR 的脚本在 PASE 下会报 Bad interpreter 或把 $'\r' 当成命令的一部分；
#   4) 恢复执行位，env.sh 收紧到 700（ACS 覆盖上传会把权限重置为 777）；
#   5) sh -n 语法检查；
#   6) env.sh 内容断言：无 REPLACE_WITH、无 b64:b64、三个关键 export 各出现一次、
#      CORS 不含 localhost、密码非空、JWT 密钥长度足够；
#   7) 校验 jar 与 config/application-ibmi.yml 在位；
#   8) 探测 curl / pgrep 是否存在，决定 check.sh 与 stop.sh 走哪条降级路径。
#
# 幂等：可重复执行。任何断言失败都以退出码 1 结束，不掩盖问题。
# 本脚本不含任何密钥或密码；密码只存在于 env.sh 里，因此不会打印它的值。
# ===========================================================================

PATH=/QOpenSys/usr/bin:/QOpenSys/pkgs/bin:$PATH
export PATH

APP_DIR=/home/iopsdesk/app
CONFIG_DIR=/home/iopsdesk/config
LOG_DIR=/home/iopsdesk/logs
JAR="$APP_DIR/iopsdesk-api-0.0.1-SNAPSHOT.jar"
CFG="$CONFIG_DIR/application-ibmi.yml"

# 参与 CRLF 清理与语法检查的脚本清单。
# 故意不含 setup.sh：正在被 sh 逐行读取的文件被就地重写会导致行为不可预期，
# 若 setup.sh 自身带 CR，先手工执行一次：
#   sed 's/\r$//' setup.sh > s.tmp && mv s.tmp setup.sh
SCRIPTS='start.sh stop.sh check.sh env.sh'

EXPECTED_LINES=59
EXPECTED_JAR_SIZE=78590109

FAIL=0
ok()   { echo "[setup][OK]   $*"; }
warn() { echo "[setup][WARN] $*"; }
bad()  { echo "[setup][FAIL] $*" >&2; FAIL=1; }

# 统计文件里 CR 的个数：用 tr 删除 CR 前后的字节数差，比 od/grep 更稳
cr_count() {
  _total=$(wc -c < "$1" | tr -d ' ')
  _crless=$(tr -d '\r' < "$1" | wc -c | tr -d ' ')
  echo $((_total - _crless))
}

echo "== 1. 目录 =="
for d in "$APP_DIR" "$CONFIG_DIR" "$LOG_DIR"; do
  if [ -d "$d" ]; then
    ok "目录存在 $d"
  elif mkdir -p "$d" 2>/dev/null; then
    ok "已创建 $d"
  else
    bad "无法创建目录 $d"
  fi
done

if ! cd "$APP_DIR" 2>/dev/null; then
  bad "无法进入 $APP_DIR"
  echo "[setup][FAIL] 目录不可用，中止。" >&2
  exit 1
fi

echo "== 2. 文件清单 =="
for f in $SCRIPTS setup.sh; do
  if [ -f "$f" ]; then
    ok "$f $(wc -c < "$f" | tr -d ' ') 字节"
  else
    bad "缺少 $f"
  fi
done

echo "== 3. 换行符（CRLF -> LF）=="
for f in $SCRIPTS; do
  [ -f "$f" ] || continue
  n=$(cr_count "$f")
  if [ "$n" -eq 0 ]; then
    ok "$f 已是 LF"
  elif sed 's/\r$//' "$f" > "$f.tmp" 2>/dev/null && mv "$f.tmp" "$f"; then
    ok "$f 去除 $n 个 CR"
  else
    bad "$f 去除 CR 失败"
    rm -f "$f.tmp"
  fi
done
if [ -f setup.sh ] && [ "$(cr_count setup.sh)" -ne 0 ]; then
  warn "setup.sh 自身含 CR；若本脚本执行异常，先手工执行：sed 's/\r\$//' setup.sh > s.tmp && mv s.tmp setup.sh"
fi

echo "== 4. 权限 =="
for f in start.sh stop.sh check.sh; do
  if [ -f "$f" ] && chmod +x "$f"; then
    ok "$f -> 可执行"
  else
    bad "chmod +x $f 失败"
  fi
done
if [ -f env.sh ] && chmod 700 env.sh; then
  ok "env.sh -> 700"
else
  bad "chmod 700 env.sh 失败"
fi
mode=$(ls -l env.sh 2>/dev/null | awk '{print $1}')
if [ "$mode" = "-rwx------" ]; then
  ok "env.sh 权限 $mode"
else
  bad "env.sh 权限为 $mode，期望 -rwx------（含明文密码，不能对同组/其他用户可读）"
fi

echo "== 5. 语法检查 =="
for f in $SCRIPTS; do
  [ -f "$f" ] || continue
  if sh -n "$f" 2>/dev/null; then
    ok "$f 语法通过"
  else
    bad "$f 语法错误："
    sh -n "$f" 2>&1 | head -5
  fi
done

echo "== 6. env.sh 内容断言 =="
if [ ! -f env.sh ]; then
  bad "env.sh 不存在，跳过内容断言"
else
  lines=$(awk 'END{print NR}' env.sh)
  if [ "$lines" -eq "$EXPECTED_LINES" ]; then
    ok "行数 $lines"
  else
    warn "行数 $lines，手册基线为 $EXPECTED_LINES（手工增删过变量属正常，但需确认没有行被注释吞掉）"
  fi

  if grep -q 'REPLACE_WITH' env.sh; then
    bad "仍残留 REPLACE_WITH 占位符（$(grep -c 'REPLACE_WITH' env.sh) 处）："
    grep -n 'REPLACE_WITH' env.sh | head -3
  else
    ok "无 REPLACE_WITH 残留"
  fi

  if grep -q 'b64:b64' env.sh; then
    bad "JWT_KEYS 出现 b64:b64 双前缀，base64 解码会失败"
  else
    ok "JWT_KEYS 无重复前缀"
  fi

  for key in 'export JWT_KEYS=' 'export SPRING_DATASOURCE_PASSWORD=' 'export CORS_ALLOWED_ORIGINS=' 'export AS400_SERVER_HOSTS='; do
    n=$(grep -c "^$key" env.sh)
    if [ "$n" -eq 1 ]; then
      ok "$key 出现 1 次"
    else
      bad "$key 出现 $n 次，期望 1（为 0 说明该行被上一行注释吞掉了）"
    fi
  done

  secret=$(grep '^export JWT_KEYS=' env.sh | sed -n "s/^export JWT_KEYS='k1=b64:\(.*\)'$/\1/p")
  if [ ${#secret} -lt 44 ]; then
    bad "JWT 密钥长度 ${#secret} 字符，32 字节 base64 应为 44 字符"
  else
    ok "JWT 密钥长度 ${#secret} 字符"
  fi

  pwd_line=$(grep '^export SPRING_DATASOURCE_PASSWORD=' env.sh | head -1)
  if [ -z "$pwd_line" ] || [ "$pwd_line" = "export SPRING_DATASOURCE_PASSWORD=''" ]; then
    bad "SPRING_DATASOURCE_PASSWORD 为空"
  else
    ok "SPRING_DATASOURCE_PASSWORD 已填写（值不打印）"
  fi

  cors_line=$(grep '^export CORS_ALLOWED_ORIGINS=' env.sh | head -1)
  if echo "$cors_line" | grep -Eq 'localhost|127\.|0\.0\.0\.0|\[::1\]'; then
    bad "CORS 仍含本地地址，ProductionConfigGuard 会拒绝启动: $cors_line"
  elif [ "$cors_line" = "export CORS_ALLOWED_ORIGINS='*'" ]; then
    bad "CORS 为通配 *，ProductionConfigGuard 会拒绝启动"
  else
    ok "CORS 已收敛: $cors_line"
  fi
fi

echo "== 7. 产物与外部配置 =="
if [ -f "$JAR" ]; then
  # PASE/QSH 的 wc 在非 C locale 下对二进制内容会报 "Invalid wide character"，
  # 导致字节数为空、检查退化为 WARN。用 ls -l 取第 5 字段更稳。
  jsz=$(ls -l "$JAR" | awk '{print $5}')
  if [ "$jsz" -eq "$EXPECTED_JAR_SIZE" ]; then
    ok "jar $jsz 字节"
  else
    warn "jar $jsz 字节，手册记录 $EXPECTED_JAR_SIZE（代码有改动时属正常）"
  fi
else
  bad "缺少 jar: $JAR"
fi

if [ -f "$CFG" ]; then
  ok "application-ibmi.yml $(wc -c < "$CFG" | tr -d ' ') 字节"
else
  bad "缺少 $CFG：logging.file.path 会回落到 jar 内 /home/iopsdesk/logs（无权限），日志写不出来"
fi

echo "== 8. 环境参数快照（不打印密码）=="
if [ -f env.sh ]; then
  if grep -q '^export AS400_SERVERS=' env.sh; then
    echo "[setup][INFO] $(grep '^export AS400_SERVERS=' env.sh)"
  else
    bad "env.sh 缺少 AS400_SERVERS（4 台 LPAR 列表）"
  fi
  hosts_line=$(grep '^export AS400_SERVER_HOSTS=' env.sh | head -1)
  if echo "$hosts_line" | grep -q 'REPLACE_WITH'; then
    bad "AS400_SERVER_HOSTS 仍含 REPLACE_WITH 占位符（真实模式 4 台必须都填）: $hosts_line"
  else
    ok "AS400_SERVER_HOSTS 已填写 $hosts_line"
  fi
  if grep -q "libraries=IOPSDESK" env.sh; then
    ok "两个 JDBC 模板都指向 libraries=IOPSDESK"
  else
    bad "env.sh 里 CONTROL_DB_URL_TEMPLATE / AS400_URL_TEMPLATE 未指向 libraries=IOPSDESK"
  fi
fi

echo "== 9. 运行期工具 =="
if command -v curl >/dev/null 2>&1; then
  ok "curl 可用（check.sh 校验 /actuator/health 内容）"
else
  warn "无 curl，check.sh 将降级为 nc 端口探针（只证明端口在监听）"
fi
if command -v pgrep >/dev/null 2>&1; then
  ok "pgrep 可用（stop.sh 按 jar 名精确匹配）"
else
  warn "无 pgrep，stop.sh 将回退 ps -ef | grep"
fi

echo
if [ "$FAIL" -ne 0 ]; then
  echo "[setup][FAIL] 存在未通过项，请按上面的 [FAIL] 逐条处理后重新执行：sh $APP_DIR/setup.sh" >&2
  exit 1
fi

echo "[setup][OK] 全部检查通过。下一步："
echo "  1) 退出 PASE：exit"
echo "  2) 5250 命令行提交批作业："
echo "     SBMJOB CMD(CALL PGM(QP2SHELL2) PARM('$APP_DIR/env.sh')) JOB(IOPSDESK) JOBQ(QUSRNOMAX) ALWMLTTHD(*YES)"
echo "     （自有 LPAR 可用 QBATCH；QUSRNOMAX 不需要 *JOBCTL，两种都能用）"
echo "  3) 等 20 秒后验证："
echo "     sh $APP_DIR/check.sh"
echo "     tail -n 60 $LOG_DIR/iopsdesk-api.log"
echo "  4) 停止：sh $APP_DIR/stop.sh"
exit 0