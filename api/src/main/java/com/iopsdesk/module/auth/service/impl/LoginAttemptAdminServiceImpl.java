package com.iopsdesk.module.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.config.SqlDialect;
import com.iopsdesk.module.auth.entity.LoginAttempt;
import com.iopsdesk.module.auth.mapper.LoginAttemptMapper;
import com.iopsdesk.module.auth.service.LoginAttemptAdminService;
import com.iopsdesk.module.auth.vo.LoginAttemptVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoginAttemptAdminServiceImpl implements LoginAttemptAdminService {

    /** 管理页面只用于处理个别被锁账号，没必要翻全表。 */
    private static final int MAX_ROWS = 200;

    private final LoginAttemptMapper loginAttemptMapper;
    private final SqlDialect dialect;

    @Override
    public List<LoginAttemptVO> list() {
        LocalDateTime now = LocalDateTime.now();
        return loginAttemptMapper.selectList(new LambdaQueryWrapper<LoginAttempt>()
                        // FAIL_COUNT = 0 的行只可能是并发残留，不展示；避免管理页塞满正常账号
                        .gt(LoginAttempt::getFailCount, 0)
                        .orderByDesc(LoginAttempt::getLockedUntil)
                        .orderByDesc(LoginAttempt::getUpdateTime)
                        .last(dialect.limit(MAX_ROWS)))
                .stream()
                .map(attempt -> LoginAttemptVO.from(attempt, now))
                .toList();
    }

    @Override
    public boolean unlock(String username) {
        // 登录时用户名已统一大写，解锁必须同样规范化，否则大小写不一致会删不到行
        String user = TextNormalizer.upperOrEmpty(username);
        if (user.isEmpty()) {
            return false;
        }
        int removed = loginAttemptMapper.delete(
                new LambdaQueryWrapper<LoginAttempt>().eq(LoginAttempt::getUsername, user));
        if (removed > 0) {
            log.info("已解除登录锁定 username={} rows={}", user, removed);
        }
        return removed > 0;
    }
}
