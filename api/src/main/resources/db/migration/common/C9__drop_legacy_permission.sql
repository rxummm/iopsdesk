-- ============================================================
-- C9__drop_legacy_permission.sql
-- P4：判定真源已经迁到 ACCESS_GRANT，删除旧的布尔/枚举权限列与超管表。
-- 必须在 C8 把数据搬完之后执行，否则会丢配置。
-- ============================================================

ALTER TABLE MENU_PERMISSION DROP COLUMN ACCESS_LEVEL;
ALTER TABLE MENU_PERMISSION DROP COLUMN ALLOWED_GROUPS;
ALTER TABLE MENU_PERMISSION DROP COLUMN REQUIRE_USER_GRANT;

DROP TABLE IF EXISTS SUPER_ADMIN;
DROP TABLE IF EXISTS DEMO_USER_MENU;
