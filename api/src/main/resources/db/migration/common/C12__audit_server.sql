-- ============================================================
-- C12__audit_server.sql
-- AUDIT_LOG 保持全局集中（不随 LPAR 下沉），否则无法回答“谁切到了哪台”。
-- 因此审计行必须自带 SERVER 列，才能区分这条记录发生在哪台 LPAR。
-- 兼容：本脚本在每个库各跑一次（common 脚本），SCHEMA_VERSION 保证只执行一次。
-- ============================================================

ALTER TABLE AUDIT_LOG
    ADD COLUMN SERVER VARCHAR(32) NULL COMMENT '审计发生时的 AS400 服务器';

CREATE INDEX IDX_AUDIT_LOG_SERVER ON AUDIT_LOG (SERVER);