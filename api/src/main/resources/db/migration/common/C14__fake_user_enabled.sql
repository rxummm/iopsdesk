-- ============================================================
-- C14__fake_user_enabled.sql  (MySQL 模拟环境专用)
-- FAKE_USER 增加 ENABLED 列，使 fake 模式也能校验「用户存在且启用」，
-- 与真实 AS400 的 QSYS2.USER_INFO.STATUS = '*ENABLED' 行为完全对齐：
--   登录（validateSignon）与切换 LPAR（existsEnabled）共用同一套判定，
--   真实环境只需把这两处查询换成 QSYS2.USER_INFO，无需再补任何检查。
-- 真实 AS400 环境没有 FAKE_USER 表（登录走 AS400.validateSignon），本脚本随之废弃。
-- 幂等：列已存在时不再 ALTER；演示数据只按库名/主键修正，重复执行结果不变。
-- 约定：COMMENT / 字符串字面量中禁止出现分号（迁移器按分号切分语句）。
-- ============================================================

-- ---- 1. 新增 ENABLED 列（1=启用，0=停用，等价 AS400 *DISABLED） ----
SET @sql = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'FAKE_USER'
        AND COLUMN_NAME = 'ENABLED') = 0,
    'ALTER TABLE FAKE_USER ADD COLUMN ENABLED TINYINT NOT NULL DEFAULT 1 COMMENT ''1=启用 0=停用（等价 AS400 STATUS=*DISABLED）''',
    'SELECT 1'));
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---- 2. 存量演示账号一律视为启用 ----
UPDATE FAKE_USER SET ENABLED = 1 WHERE ENABLED IS NULL OR ENABLED NOT IN (0, 1);

-- ---- 3. 演示差异：让「目标机用户被停用 / 目标机用户不存在」两个分支可以现场验证 ----
-- 4 台 LPAR 的 FAKE_USER 原本完全一致，切换时"切不过去"的分支无法演示。
-- 库名取 AS400_SERVER_DATABASES 的默认值（US400HK=iopsdesk_us400hk、US400HKD=iopsdesk_us400hkd）；
-- 改了库名后本段自动变成空操作（不报错），只影响演示效果，不影响功能。
-- 3.1 US400HK：SALES1 被停用（登录 CND 后切 HK 应提示"目标机用户未启用"）
UPDATE FAKE_USER SET ENABLED = 0
WHERE USERNAME = 'SALES1' AND DATABASE() = 'iopsdesk_us400hk';

-- 3.2 默认机（US400CND = iopsdeskdb）：新增只在 CND 存在的演示账号 CNDONLY，
--     登录 CND 后切到 CNA/HK/HKD 应提示"目标机无此用户"。
--     用 INSERT IGNORE + DATABASE() 过滤，其他 3 台库里不会出现该账号。
INSERT IGNORE INTO FAKE_USER (USERNAME, PASSWORD, REMARK, ENABLED)
SELECT 'CNDONLY', '123456', '仅在 CND 存在的演示账号，用于验证切换时目标机无此用户', 1
FROM DUAL WHERE DATABASE() = 'iopsdeskdb';
-- FAKE_USER_GROUP 没有唯一键，用 NOT EXISTS 保证重复执行不会插入重复行
INSERT INTO FAKE_USER_GROUP (USER_PROFILE_NAME, GROUP_PROFILE_NAME)
SELECT 'CNDONLY', 'GRPSALES'
FROM DUAL
WHERE DATABASE() = 'iopsdeskdb'
  AND NOT EXISTS (SELECT 1 FROM FAKE_USER_GROUP
                  WHERE USER_PROFILE_NAME = 'CNDONLY' AND GROUP_PROFILE_NAME = 'GRPSALES');