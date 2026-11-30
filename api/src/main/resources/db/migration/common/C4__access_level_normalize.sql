-- ============================================================
-- C4__access_level_normalize.sql
-- 目标模型：ACCESS_LEVEL 只有 PUBLIC / LOGIN 两类。
-- 原 GROUP 菜单统一改为 LOGIN：非公共菜单登录后是否展示/可访问
-- 完全由 SUPER_ADMIN -> 用户级白名单 -> 用户组 + ALLOWED_GROUPS 决定。
-- 本脚本只改 ACCESS_LEVEL，不修改你手工调整的 ALLOWED_GROUPS。
-- ============================================================

UPDATE MENU_PERMISSION SET ACCESS_LEVEL = 'LOGIN' WHERE ACCESS_LEVEL = 'GROUP';
