-- ============================================================
-- C18__user_token_version.sql
-- 按用户的令牌版本：管理员“强制下线”只需把该用户版本 +1，
-- 所有节点在下一个校验周期（默认 ≤10 秒）内拒绝旧 access/refresh token。
-- 与 REVOKED_TOKEN 的分工：
--   REVOKED_TOKEN   —— 单个 refreshToken 的吊销（登出、轮换）
--   USER_TOKEN_VERSION —— 某用户“全部会话”作废（离职、账号被盗）
-- 未出现在本表中的用户版本视为 0，因此本次升级前签发的旧 token 仍然可用，直到自然过期。
-- ============================================================

CREATE TABLE IF NOT EXISTS USER_TOKEN_VERSION (
  USERNAME VARCHAR(128) NOT NULL PRIMARY KEY,
  VERSION INT NOT NULL DEFAULT 0,
  UPDATE_TIME DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
