-- ============================================================
-- C7__notification.sql
-- 通知中心：按用户存储，前端顶栏读取未读数、标记已读。
-- 当前没有“系统事件 -> 通知”的生产者，先用种子数据保证页面可用；
-- 后续可在权限重载、服务器切换等动作后写入本表。
-- ============================================================

CREATE TABLE IF NOT EXISTS NOTIFICATION (
    ID BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    USERNAME VARCHAR(128) NOT NULL,
    TITLE VARCHAR(128) NOT NULL,
    CONTENT VARCHAR(512),
    TYPE VARCHAR(16) NOT NULL DEFAULT 'INFO',
    READ_FLAG TINYINT NOT NULL DEFAULT 0,
    CREATE_TIME DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY IDX_NOTIFICATION_USER (USERNAME, READ_FLAG, CREATE_TIME)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO NOTIFICATION (USERNAME, TITLE, CONTENT, TYPE)
SELECT USERNAME, '欢迎使用 iOpsDesk', '通知中心已接入后端接口，可按用户读取与标记已读。', 'INFO' FROM FAKE_USER;

INSERT INTO NOTIFICATION (USERNAME, TITLE, CONTENT, TYPE)
SELECT USERNAME, '权限模型提醒', '当前项目使用 IBM i 用户组授权，未引入角色表、权限码与按钮权限。', 'WARNING' FROM FAKE_USER;
