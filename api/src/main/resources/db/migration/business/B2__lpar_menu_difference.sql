-- ============================================================
-- B2__lpar_menu_difference.sql  (仅 fake-mode 演示环境)
-- 背景：common 脚本（C1..C11）现在会在 4 个业务库各跑一遍，保证 4 台 LPAR
--       初始数据一致；本脚本再按 DATABASE() 故意做出差异，用来验证
--       「切换 LPAR 后菜单与权限整体刷新」这件事真的生效。
-- 差异设计（US400CND = iopsdeskdb 保持完整基线）：
--   US400CNA 不开放「库位管理」LOCATION
--   US400HK  不开放「销售报表」SALES_REPORT /「财务对账」FIN_REPORT
--   US400HKD 不开放「性能监控」MONITOR_PERF，且销售组不再进入运维区
--   US400HKD 额外把「订单管理」开给财务组（反向差异，不只是“砍菜单”）
-- 幂等：只改 STATUS / INSERT IGNORE，重复执行结果不变。
-- 真实 AS400 部署时本脚本整体废弃。
-- ============================================================

UPDATE ACCESS_GRANT
SET STATUS = 'REVOKED', REASON = '演示差异：CNA 不开放库位管理'
WHERE DATABASE() = 'iopsdesk_us400cna'
  AND STATUS = 'ACTIVE'
  AND MENU_KEY = 'LOCATION';

UPDATE ACCESS_GRANT
SET STATUS = 'REVOKED', REASON = '演示差异：HK 不开放销售/财务报表'
WHERE DATABASE() = 'iopsdesk_us400hk'
  AND STATUS = 'ACTIVE'
  AND MENU_KEY IN ('SALES_REPORT', 'FIN_REPORT');

UPDATE ACCESS_GRANT
SET STATUS = 'REVOKED', REASON = '演示差异：HKD 不开放性能监控'
WHERE DATABASE() = 'iopsdesk_us400hkd'
  AND STATUS = 'ACTIVE'
  AND MENU_KEY = 'MONITOR_PERF';

UPDATE ACCESS_GRANT
SET STATUS = 'REVOKED', REASON = '演示差异：HKD 销售组不再进入运维区'
WHERE DATABASE() = 'iopsdesk_us400hkd'
  AND STATUS = 'ACTIVE'
  AND SUBJECT_TYPE = 'GROUP'
  AND SUBJECT_ID = 'GRPSALES'
  AND MENU_KEY = 'ROOT_OPS';

INSERT IGNORE INTO ACCESS_GRANT (SUBJECT_TYPE, SUBJECT_ID, MENU_KEY, CAP, SOURCE, REASON)
SELECT 'GROUP', 'GRPFIN', 'ORDER', 'USE', 'ADMIN', '演示差异：HKD 把订单管理开给财务组'
FROM DUAL
WHERE DATABASE() = 'iopsdesk_us400hkd';