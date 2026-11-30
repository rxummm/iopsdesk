-- ============================================================
-- C13__revoke_grpsales_ops.sql
-- 普通业务组不应出现在运维区：撤销销售组（GRPSALES）的两条 OPS 授权。
-- C8 当初为了让「同菜单不同组不同待遇」可演示，给销售组开了
--   MONITOR_PERF(USE) + ROOT_OPS(VIEW)
-- 结果 SALES1 的侧边栏出现「运维 / AS400运维」目录并带「需授权」标签，
-- 与「普通用户看不到运维区」的设计相冲突。
-- 撤销后 GRPSALES 与 GRPINV 等普通组一致：只在业务区；
-- 运维区仅运维组（GRPIT）与个人超管可见。
-- 「同组不同待遇」的演示改由业务区差异承担（见 B2：HK 撤 SALES_REPORT、
-- CNA 撤 LOCATION、HKD 反向把 ORDER 开给 GRPFIN）。
-- 幂等：只改 ACTIVE 行，重复执行结果不变。
-- ============================================================

UPDATE ACCESS_GRANT
SET STATUS = 'REVOKED', REASON = '普通业务组不进运维区：撤销销售组 OPS 授权'
WHERE SUBJECT_TYPE = 'GROUP'
  AND SUBJECT_ID = 'GRPSALES'
  AND MENU_KEY IN ('ROOT_OPS', 'MONITOR_PERF')
  AND STATUS = 'ACTIVE';