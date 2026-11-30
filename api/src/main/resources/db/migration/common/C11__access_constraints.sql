-- ============================================================================
-- C11 权限体系数据库层约束（设计 §3.1 防线 4：数据库 CHECK 约束）
-- 背景：写入层（AccessGrantService）与启动巡检（PermissionConsistencyChecker）
--       已做业务校验，但数据库仍是最后一道防线。这里把"结构上不可能合法"的组合
--       固化为 CHECK 约束，任何绕过服务层的直连写入都会被拒绝。
-- 兼容性：标准 SQL CHECK，MySQL 8.0.16+ 与 Db2 for i 均支持；
--         不使用存储过程 / BEGIN-END 块，保持脚本级事务可整体回滚。
-- 数据前置：升级前已校验存量数据无违反（24 行授权全部通过）。
-- ============================================================================

ALTER TABLE ACCESS_GRANT ADD CONSTRAINT CK_GRANT_CAP
    CHECK (CAP IN ('USE', 'VIEW', 'NONE'));

ALTER TABLE ACCESS_GRANT ADD CONSTRAINT CK_GRANT_STATUS
    CHECK (STATUS IN ('ACTIVE', 'REVOKED', 'EXPIRED'));

ALTER TABLE ACCESS_GRANT ADD CONSTRAINT CK_GRANT_SUBJECT_TYPE
    CHECK (SUBJECT_TYPE IN ('USER', 'GROUP', 'EVERYONE'));

-- 组级 NONE 在求值层会被 max 合并吃掉，写了也不生效，直接禁止
ALTER TABLE ACCESS_GRANT ADD CONSTRAINT CK_GRANT_GROUP_NO_NONE
    CHECK (SUBJECT_TYPE <> 'GROUP' OR CAP <> 'NONE');

-- EVERYONE 主体固定为 '*'
ALTER TABLE ACCESS_GRANT ADD CONSTRAINT CK_GRANT_EVERYONE_STAR
    CHECK (SUBJECT_TYPE <> 'EVERYONE' OR SUBJECT_ID = '*');

-- 管理员通配键 '*' 只能授给 USER
ALTER TABLE ACCESS_GRANT ADD CONSTRAINT CK_GRANT_WILDCARD_USER_ONLY
    CHECK (MENU_KEY <> '*' OR SUBJECT_TYPE = 'USER');

ALTER TABLE ACCESS_REQUEST ADD CONSTRAINT CK_REQUEST_STATUS
    CHECK (STATUS IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'));

ALTER TABLE ACCESS_APPROVER ADD CONSTRAINT CK_APPROVER_SCOPE_TYPE
    CHECK (SCOPE_TYPE IN ('GROUP', 'ZONE', 'ALL'));