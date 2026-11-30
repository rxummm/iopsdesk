-- ============================================================
-- C6__menu_maintenance.sql
-- 支撑参考项目风格的菜单/路由维护：启用状态、显示状态、路由路径、组件路径。
-- ENABLED=0 / VISIBLE=0 的菜单不下发给前端，但菜单管理页仍可维护。
-- ============================================================

ALTER TABLE MENU_PERMISSION
    ADD COLUMN ENABLED TINYINT NOT NULL DEFAULT 1 COMMENT '1=启用，0=停用（完全不下发）',
    ADD COLUMN VISIBLE TINYINT NOT NULL DEFAULT 1 COMMENT '1=显示，0=隐藏（不下发菜单项）',
    ADD COLUMN PATH VARCHAR(128) NULL COMMENT '前端路由 path',
    ADD COLUMN COMPONENT VARCHAR(128) NULL COMMENT '前端组件路径';
