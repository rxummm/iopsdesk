-- ============================================================
-- C16__token_revocation.sql
-- refreshToken 吊销名单：从进程内 Map 迁到控制库表。
-- 多实例部署时，任一节点登出/轮换后其他节点必须立刻拒绝旧 jti，
-- 否则被轮换掉的 refreshToken 还能在另一台机器上继续换新令牌。
-- 数据只写控制库（不在 LPAR 之间复制），业务库里的同名表保持空表。
-- ============================================================

CREATE TABLE IF NOT EXISTS REVOKED_TOKEN (
  JTI VARCHAR(64) NOT NULL PRIMARY KEY,
  EXPIRES_AT DATETIME(3) NOT NULL,
  CREATE_TIME DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY IDX_REVOKED_EXPIRES (EXPIRES_AT)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
