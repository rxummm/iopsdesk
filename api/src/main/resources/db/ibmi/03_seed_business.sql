-- ============================================================
-- Db2 for i —— 业务库种子数据（每台 LPAR 各执行一次）
-- 等价于 MySQL C1/C8/C10/C13/C15 的最终状态；按现场用户/组调整。
-- 本文件不含 FAKE_USER / FAKE_USER_GROUP（生产不建模拟表）。
-- ============================================================

INSERT INTO MENU_PERMISSION
 (MENU_KEY, MENU_NAME, SORT_ORDER, PARENT_KEY, MENU_TYPE, ROUTE_NAME, ICON, ENABLED, VISIBLE, PATH, COMPONENT, ZONE, OWNER_GROUP) VALUES
 ('ROOT_PUBLIC', '公共', 0, NULL, 'DIR', NULL, 'HomeFilled', 1, 1, NULL, NULL, 'PUBLIC', NULL),
 ('ROOT_WORK', '业务', 10, NULL, 'DIR', NULL, 'Folder', 1, 1, NULL, NULL, 'WORK', NULL),
 ('ROOT_OPS', '运维', 900, NULL, 'DIR', NULL, 'Monitor', 1, 1, NULL, NULL, 'OPS', NULL),
 ('HOME', '首页', 1, 'ROOT_PUBLIC', 'MENU', 'home', 'Home', 1, 1, '/', NULL, 'PUBLIC', NULL),
 ('HELP', '使用帮助', 2, 'ROOT_PUBLIC', 'MENU', 'help', 'QuestionFilled', 1, 1, '/help', NULL, 'PUBLIC', NULL),
 ('ABOUT', '关于', 3, 'ROOT_PUBLIC', 'MENU', 'about', 'InfoFilled', 1, 1, '/about', NULL, 'PUBLIC', NULL),
 ('BUSINESS', '业务管理', 10, 'ROOT_WORK', 'DIR', NULL, 'Folder', 1, 1, NULL, NULL, 'WORK', NULL),
 ('ORDER', '订单管理', 11, 'BUSINESS', 'MENU', 'orders', 'Document', 1, 1, '/orders', NULL, 'WORK', 'GRPSALES'),
 ('SALES_REPORT', '销售报表', 12, 'BUSINESS', 'MENU', 'sales-report', 'DataAnalysis', 1, 1, '/sales-report', NULL, 'WORK', 'GRPSALES'),
 ('FIN_REPORT', '财务对账', 13, 'BUSINESS', 'MENU', 'fin-report', 'Wallet', 1, 1, '/fin-report', NULL, 'WORK', 'GRPFIN'),
 ('ACCESS', '权限申请', 14, 'ROOT_WORK', 'MENU', 'access', 'Lock', 1, 1, '/access', NULL, 'WORK', 'GRPIT'),
 ('INVENTORY', '库存管理', 20, 'BUSINESS', 'DIR', NULL, 'Folder', 1, 1, NULL, NULL, 'WORK', 'GRPINV'),
 ('INVENTORY_QUERY', '库存查询', 21, 'INVENTORY', 'MENU', 'inventory-query', 'Box', 1, 1, '/inventory-query', NULL, 'WORK', 'GRPINV'),
 ('LOCATION', '库位管理', 22, 'INVENTORY', 'MENU', 'location', 'Location', 1, 1, '/location', NULL, 'WORK', 'GRPINV'),
 ('INVENTORY_MANAGE', '库存维护', 23, 'INVENTORY', 'MENU', NULL, 'Edit', 1, 0, NULL, NULL, 'WORK', 'GRPINV'),
 ('AS400_OPS', 'AS400运维', 30, 'ROOT_OPS', 'DIR', NULL, 'Monitor', 1, 1, NULL, NULL, 'OPS', 'GRPIT'),
 ('MONITOR_JOB', '作业监控', 31, 'AS400_OPS', 'MENU', 'monitor-job', 'Cpu', 1, 1, '/monitor/job', NULL, 'OPS', 'GRPIT'),
 ('MONITOR_PERF', '性能监控', 32, 'AS400_OPS', 'MENU', 'monitor-perf', 'TrendCharts', 1, 1, '/monitor/performance', NULL, 'OPS', 'GRPIT'),
 ('MONITOR_MSG', '消息队列', 33, 'AS400_OPS', 'MENU', 'monitor-msg', 'Message', 1, 1, '/monitor/messages', NULL, 'OPS', 'GRPIT'),
 ('MONITOR_SYS', '系统状态', 34, 'AS400_OPS', 'MENU', 'monitor-sys', 'Monitor', 1, 1, '/monitor/system', NULL, 'OPS', 'GRPIT'),
 ('SYSTEM', '系统管理', 90, 'ROOT_OPS', 'MENU', 'system', 'Setting', 1, 1, '/system', NULL, 'OPS', 'GRPIT');

INSERT INTO ACCESS_GRANT
 (SUBJECT_TYPE, SUBJECT_ID, MENU_KEY, CAP, SOURCE, STATUS, REASON) VALUES
 ('EVERYONE', '*', 'ROOT_WORK', 'VIEW', 'BASELINE', 'ACTIVE', '业务区入口默认可见'),
 ('EVERYONE', '*', 'ACCESS', 'USE', 'BASELINE', 'ACTIVE', '所有登录用户可进入权限申请页'),
 ('GROUP', 'GRPINV', 'INVENTORY', 'USE', 'BASELINE', 'ACTIVE', '库存组默认放开'),
 ('GROUP', 'GRPINV', 'INVENTORY_QUERY', 'USE', 'BASELINE', 'ACTIVE', '库存组默认放开'),
 ('GROUP', 'GRPINV', 'LOCATION', 'VIEW', 'BASELINE', 'ACTIVE', '库位维护需单独申请'),
 ('GROUP', 'GRPINV', 'INVENTORY_MANAGE', 'USE', 'BASELINE', 'ACTIVE', '库存组默认维护权限'),
 ('GROUP', 'GRPSALES', 'ORDER', 'USE', 'BASELINE', 'ACTIVE', '销售组默认放开'),
 ('GROUP', 'GRPSALES', 'SALES_REPORT', 'USE', 'BASELINE', 'ACTIVE', '销售组默认放开'),
 ('GROUP', 'GRPFIN', 'FIN_REPORT', 'USE', 'BASELINE', 'ACTIVE', '财务组默认放开'),
 ('GROUP', 'GRPIT', 'ROOT_OPS', 'USE', 'ADMIN', 'ACTIVE', '运维组可见运维区'),
 ('GROUP', 'GRPIT', 'AS400_OPS', 'USE', 'ADMIN', 'ACTIVE', '运维组默认放开'),
 ('GROUP', 'GRPIT', 'MONITOR_JOB', 'USE', 'ADMIN', 'ACTIVE', '运维组默认放开'),
 ('GROUP', 'GRPIT', 'MONITOR_PERF', 'USE', 'ADMIN', 'ACTIVE', '运维组默认放开'),
 ('GROUP', 'GRPIT', 'MONITOR_MSG', 'USE', 'ADMIN', 'ACTIVE', '运维组默认放开'),
 ('GROUP', 'GRPIT', 'MONITOR_SYS', 'USE', 'ADMIN', 'ACTIVE', '运维组默认放开'),
 ('USER', 'ITADMIN', '*', 'USE', 'ADMIN', 'ACTIVE', '系统管理员'),
 ('USER', 'ITADMIN', 'SYSTEM', 'USE', 'ADMIN', 'ACTIVE', '系统管理入口'),
 ('USER', 'ITADMIN', 'ROOT_OPS', 'USE', 'ADMIN', 'ACTIVE', '运维区入口');

-- 审批人：用户名按现场 AS400 profile 调整
INSERT INTO ACCESS_APPROVER (SCOPE_TYPE, SCOPE_ID, USERNAME, ENABLED, REMARK) VALUES
 ('ZONE', 'WORK', 'ITADMIN', 1, 'IT 兜底审批'),
 ('ZONE', 'OPS', 'ITADMIN', 1, '运维区审批'),
 ('GROUP', 'GRPSALES', 'SALES1', 1, '销售主管'),
 ('GROUP', 'GRPSALES', 'MULTI1', 1, '销售备份'),
 ('GROUP', 'GRPFIN', 'FIN1', 1, '财务主管'),
 ('GROUP', 'GRPFIN', 'MULTI1', 1, '财务备份'),
 ('GROUP', 'GRPINV', 'INV1', 1, '仓储主管'),
 ('GROUP', 'GRPINV', 'INV2', 1, '仓储备份'),
 ('GROUP', 'GRPIT', 'CNAOP', 1, 'IT 值班主管');
