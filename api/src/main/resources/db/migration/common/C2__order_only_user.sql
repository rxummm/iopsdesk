-- ============================================================
-- C2__order_only_user.sql  (MySQL 模拟环境专用)
-- 增加演示账号 ORDERONLY：只能访问“业务管理 / 订单管理”，
-- 不能访问库存管理和 AS400运维（GROUP 菜单）。
-- 真实 AS400 环境必须废弃本脚本与 DEMO_USER_MENU 表，
-- 用户可见菜单应由正式权限系统（组 + 角色）控制。
-- ============================================================

CREATE TABLE IF NOT EXISTS DEMO_USER_MENU (
    ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    USERNAME VARCHAR(128) NOT NULL,
    MENU_KEY VARCHAR(64) NOT NULL,
    UNIQUE KEY UQ_DEMO_USER_MENU (USERNAME, MENU_KEY)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT IGNORE INTO FAKE_USER (USERNAME, PASSWORD, REMARK) VALUES
('ORDERONLY', '123456', '仅订单管理演示账号');

INSERT IGNORE INTO DEMO_USER_MENU (USERNAME, MENU_KEY) VALUES
('ORDERONLY', 'BUSINESS'),
('ORDERONLY', 'ORDER');
