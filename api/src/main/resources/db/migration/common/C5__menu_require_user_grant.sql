-- ============================================================
-- C5__menu_require_user_grant.sql
-- 新增开关：某些菜单虽然组命中可见，但仍需要用户级单独授权才可访问。
-- REQUIRE_USER_GRANT = 1 且用户不在 DEMO_USER_MENU 中时：
--   菜单仍然展示（canAccess=false），前端标记红色“需授权”。
-- 默认 0，不修改你手工维护的 ALLOWED_GROUPS 数据。
-- ============================================================

ALTER TABLE MENU_PERMISSION
    ADD COLUMN REQUIRE_USER_GRANT TINYINT NOT NULL DEFAULT 0 COMMENT '1=需要用户级单独授权';
