-- ============================================================
-- C19__portable_pending_key.sql
-- N-03：把 ACCESS_REQUEST.PENDING_KEY 从 MySQL 生成列改成普通列，由应用维护。
-- 原因：Db2 for i 不支持 GENERATED ALWAYS AS ... STORED，生成列是上线阻塞项。
-- 应用侧在 INSERT 时写入 USERNAME|MENU_KEY，状态离开 PENDING 时置 NULL，
-- 唯一索引 UQ_REQ_PENDING 保持不变，语义与旧生成列完全一致。
-- 已存在的 PENDING 行在改列后按同样规则回填。
-- ============================================================

ALTER TABLE ACCESS_REQUEST MODIFY COLUMN PENDING_KEY VARCHAR(320) NULL;

UPDATE ACCESS_REQUEST
SET PENDING_KEY = CASE WHEN STATUS = 'PENDING' THEN CONCAT(USERNAME, '|', MENU_KEY) ELSE NULL END;
