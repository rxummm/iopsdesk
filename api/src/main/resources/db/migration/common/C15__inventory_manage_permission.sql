-- ============================================================
-- C15__inventory_manage_permission.sql
-- 库存读（INVENTORY_QUERY）与写（INVENTORY_MANAGE）拆分。
-- INVENTORY 本身是 DIR，不能用于 @PreAuthorize；这里新增一个隐藏 MENU 键，
-- 只参与权限求值，不出现在侧边栏。
-- ============================================================

INSERT IGNORE INTO MENU_PERMISSION
(MENU_KEY, MENU_NAME, SORT_ORDER, PARENT_KEY, MENU_TYPE, ROUTE_NAME, ICON,
 ENABLED, VISIBLE, PATH, COMPONENT, ZONE, OWNER_GROUP)
VALUES
('INVENTORY_MANAGE', '库存维护', 23, 'INVENTORY', 'MENU', NULL, 'Edit',
 1, 0, NULL, NULL, 'WORK', 'GRPINV');

-- 保持现有演示行为：库存组仍有维护权。
-- 若后续要收紧为“仅管理员可维护”，删除下面这行并新增 ADMIN 直授即可。
INSERT IGNORE INTO ACCESS_GRANT (SUBJECT_TYPE, SUBJECT_ID, MENU_KEY, CAP, SOURCE, REASON)
VALUES ('GROUP', 'GRPINV', 'INVENTORY_MANAGE', 'USE', 'BASELINE', '库存组默认维护权限');
