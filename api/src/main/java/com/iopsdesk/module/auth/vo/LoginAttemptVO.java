package com.iopsdesk.module.auth.vo;

import com.iopsdesk.module.auth.entity.LoginAttempt;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 登录失败计数 / 锁定的管理视图。
 * <p>
 * LOGIN_ATTEMPT 是控制库里的全局表（4 台 LPAR 共用一份计数），因此管理员看到的
 * 是“这个用户名在所有 LPAR 上的累计失败”，而不是某一台机器上的局部计数。
 */
@Data
public class LoginAttemptVO {

    private String username;
    private Integer failCount;
    /** 为空表示只计次、尚未锁定 */
    private LocalDateTime lockedUntil;
    /** 服务端判定的“当前是否处于锁定期”，避免前端拿本地时钟比较 */
    private Boolean locked;

    public static LoginAttemptVO from(LoginAttempt attempt, LocalDateTime now) {
        if (attempt == null) {
            return null;
        }
        LoginAttemptVO vo = new LoginAttemptVO();
        vo.setUsername(attempt.getUsername());
        vo.setFailCount(attempt.getFailCount() == null ? 0 : attempt.getFailCount());
        vo.setLockedUntil(attempt.getLockedUntil());
        vo.setLocked(attempt.getLockedUntil() != null && attempt.getLockedUntil().isAfter(now));
        return vo;
    }
}
