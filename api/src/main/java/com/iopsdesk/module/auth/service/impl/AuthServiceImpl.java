package com.iopsdesk.module.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.config.datasource.As400Servers;
import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.auth.dto.TokenVO;
import com.iopsdesk.module.auth.entity.LoginAttempt;
import com.iopsdesk.module.auth.jwt.JwtTokenProvider;
import com.iopsdesk.module.auth.mapper.LoginAttemptMapper;
import com.iopsdesk.module.auth.security.LoginUser;
import com.iopsdesk.module.access.service.AccessEvaluator;
import com.iopsdesk.module.auth.service.AuthService;
import com.iopsdesk.module.auth.service.TokenRevocationService;
import com.iopsdesk.module.auth.service.TokenVersionService;
import com.iopsdesk.module.menu.service.GroupQueryService;
import com.ibm.as400.access.AS400;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;

/**
 * 不在此处加 @Transactional：登录失败计数必须在抛异常后仍然落库。
 * <p>
 * 分层：LOGIN_ATTEMPT 全局集中（4 台 LPAR 共用一份失败计数，避免锁定阈值被放宽 4 倍）；
 * 用户目录 / 用户组 / 密码校验全部按「登录所选 LPAR」进行。
 */
@Slf4j
@Service
public class AuthServiceImpl implements AuthService {

    private static final int MAX_FAILURES = 5;
    private static final int LOCK_MINUTES = 15;

    private final LoginAttemptMapper loginAttemptMapper;
    private final GroupQueryService groupQueryService;
    private final AccessEvaluator accessEvaluator;
    private final JwtTokenProvider jwtTokenProvider;
    private final TokenRevocationService tokenRevocationService;
    private final TokenVersionService tokenVersionService;
    private final JdbcTemplate businessJdbcTemplate;
    private final As400Servers servers;

    @Value("${app.fake-mode:true}")
    private boolean fakeMode;

    public AuthServiceImpl(LoginAttemptMapper loginAttemptMapper,
                           GroupQueryService groupQueryService,
                           AccessEvaluator accessEvaluator,
                           JwtTokenProvider jwtTokenProvider,
                           TokenRevocationService tokenRevocationService,
                           TokenVersionService tokenVersionService,
                           @Qualifier("businessJdbcTemplate") JdbcTemplate businessJdbcTemplate,
                           As400Servers servers) {
        this.loginAttemptMapper = loginAttemptMapper;
        this.groupQueryService = groupQueryService;
        this.accessEvaluator = accessEvaluator;
        this.jwtTokenProvider = jwtTokenProvider;
        this.tokenRevocationService = tokenRevocationService;
        this.tokenVersionService = tokenVersionService;
        this.businessJdbcTemplate = businessJdbcTemplate;
        this.servers = servers;
    }

    @Override
    public TokenVO login(String username, String password, String server) {
        // 用户名统一大写后再参与「锁定查询 / 计数 / 密码校验」，否则 AS400 大小写不敏感的特性
        // 会让大小写变体各自拥有独立失败计数，5 次锁定形同虚设（B-01）。
        String user = TextNormalizer.upperOrEmpty(username);
        String target = servers.normalize(server);
        LocalDateTime now = LocalDateTime.now();
        LoginAttempt attempt = loginAttemptMapper.selectOne(
                new LambdaQueryWrapper<LoginAttempt>().eq(LoginAttempt::getUsername, user));

        if (attempt != null && attempt.getLockedUntil() != null && attempt.getLockedUntil().isAfter(now)) {
            // 锁定期内即使密码正确也拒绝，且与密码错误统一文案，避免账号枚举
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }

        if (!validateSignon(user, password, target)) {
            recordFailure(user, now);
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }

        if (attempt != null) {
            loginAttemptMapper.deleteById(attempt.getId());
        }
        // 登录机即当前机，后续切换只需重签 token 而不必重新输密码
        return withServer(target, () -> buildTokens(user, target, target));
    }

    @Override
    public TokenVO refresh(String refreshToken) {
        JwtTokenProvider.ParsedToken parsed = jwtTokenProvider.parseRefreshToken(refreshToken);
        LoginUser claims = parsed.user();
        if (tokenRevocationService.isRevoked(parsed.jti())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        // 强制下线后，旧 refreshToken 也不能再换新令牌（否则版本递增形同虚设）
        if (!tokenVersionService.matches(claims.getUsername(), claims.getTokenVersion())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        String server = servers.contains(claims.getServer()) ? servers.normalize(claims.getServer()) : servers.getDefaultServer();
        String loginServer = servers.contains(claims.getLoginServer()) ? servers.normalize(claims.getLoginServer()) : server;
        // 刷新时复检账号状态：禁用/删除后不能靠旧 refreshToken 续命
        if (!existsEnabled(server, claims.getUsername())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        // 轮换后旧 refreshToken 立即失效，缩小泄漏窗口
        tokenRevocationService.revoke(parsed.jti(), parsed.expiration());
        return withServer(server, () -> buildTokens(claims.getUsername(), server, loginServer));
    }

    @Override
    public void revokeRefresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        try {
            JwtTokenProvider.ParsedToken parsed = jwtTokenProvider.parseRefreshToken(refreshToken);
            tokenRevocationService.revoke(parsed.jti(), parsed.expiration());
        } catch (Exception e) {
            // 令牌已过期/被篡改时无需吊销，登出仍应成功
            log.debug("登出时解析 refreshToken 失败，忽略: {}", e.getMessage());
        }
    }

    @Override
    public TokenVO reissue(String username, String server, String loginServer) {
        String target = servers.normalize(server);
        String login = servers.contains(loginServer) ? servers.normalize(loginServer) : target;
        return withServer(target, () -> buildTokens(username, target, login));
    }

    @Override
    public boolean existsEnabled(String server, String username) {
        String user = TextNormalizer.upperOrEmpty(username);
        if (user.isEmpty()) {
            return false;
        }
        String target = servers.normalize(server);
        if (fakeMode) {
            // 模拟阶段也要校验「启用」状态，行为与下方真实 AS400 的 STATUS='*ENABLED' 对齐，
            // 切换 LPAR 时不再需要额外兜底检查（FAKE_USER.ENABLED，见 C14 迁移）。
            Integer matched = withServer(target, () -> businessJdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM FAKE_USER WHERE UPPER(USERNAME) = ? AND ENABLED = 1",
                    Integer.class, user));
            return matched != null && matched > 0;
        }
        return withServer(target, () -> {
            try {
                // QSYS2.USER_INFO.STATUS：*ENABLED / *DISABLED / *NEEDS_PASSWORD_CHANGE ...
                List<String> status = businessJdbcTemplate.queryForList(
                        "SELECT STATUS FROM QSYS2.USER_INFO WHERE UPPER(AUTHORIZATION_NAME) = ?",
                        String.class, user);
                return !status.isEmpty() && "*ENABLED".equalsIgnoreCase(status.get(0));
            } catch (Exception e) {
                log.warn("查询 {} 上用户 {} 状态失败: {}", target, user, e.getMessage());
                return false;
            }
        });
    }

    /** 把线程上下文临时切到目标 LPAR，保证组查询 / 密码校验 / 管理员判定都读目标库。 */
    private <T> T withServer(String server, Supplier<T> action) {
        return ServerContextHolder.runWith(server, action);
    }

    private TokenVO buildTokens(String rawUsername, String server, String loginServer) {
        String user = TextNormalizer.upperOrEmpty(rawUsername);
        List<String> groups = groupQueryService.queryGroups(user);
        boolean superAdmin = accessEvaluator.isAdmin(user);
        LoginUser loginUser = new LoginUser(user, groups, superAdmin, server, loginServer);
        // 新令牌带上当前版本：强制下线只递增控制库版本，不再维护“用户 → 所有 jti”的映射
        loginUser.setTokenVersion(tokenVersionService.current(user));
        return jwtTokenProvider.issue(loginUser);
    }

    /**
     * JTOpen 校验。finally 中 disconnectAllServices 防止 Signon Server 连接泄漏。
     * 明确接受：QMAXSIGN 是系统级策略，应用层无法阻止失败计数到达 IBM i 阈值，只能提前锁定减少转发。
     * 每台 LPAR 是独立系统，因此按所选 server 的主机做 Signon。
     */
    private boolean validateSignon(String username, String password, String server) {
        if (username.isEmpty() || password == null || password.isEmpty()) {
            return false;
        }
        if (fakeMode) {
            // 模拟阶段：只查目标 LPAR 库的 FAKE_USER 表（后续真实环境整段删除）。
            // 被停用的账号（ENABLED=0）与真实 AS400 的 *DISABLED 一致，登录直接失败。
            Integer matched = withServer(server, () -> businessJdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM FAKE_USER WHERE UPPER(USERNAME) = ? AND PASSWORD = ? AND ENABLED = 1",
                    Integer.class, TextNormalizer.upperOrEmpty(username), password));
            return matched != null && matched > 0;
        }
        AS400 system = new AS400(servers.hostOf(server));
        try {
            // JTOpen 的实例方法：用给定用户ID + 密码校验 Signon Server
            return system.validateSignon(username, password.toCharArray());
        } catch (Exception e) {
            log.debug("AS400.validateSignon 失败(server={}): {}", server, e.getMessage());
            return false;
        } finally {
            try {
                system.disconnectAllServices();
            } catch (Exception ignored) {
                log.debug("disconnectAllServices 忽略异常");
            }
        }
    }

    /**
     * 失败计数必须原子递增：先查后写会在并发下互相覆盖，攻击者只要同时打 5 个请求
     * 就能让计数停在 1，锁定永远不会触发（B-02）。
     */
    private void recordFailure(String username, LocalDateTime now) {
        LocalDateTime lockUntil = now.plusMinutes(LOCK_MINUTES);
        if (loginAttemptMapper.incrementFailure(username, now, MAX_FAILURES, lockUntil) > 0) {
            return;
        }
        LoginAttempt fresh = new LoginAttempt();
        fresh.setUsername(username);
        fresh.setFailCount(1);
        fresh.setLockedUntil(null);
        try {
            loginAttemptMapper.insert(fresh);
        } catch (DuplicateKeyException e) {
            // 并发下别的请求刚插入同一用户名：退回原子递增，不能让这次失败丢掉。
            loginAttemptMapper.incrementFailure(username, now, MAX_FAILURES, lockUntil);
        }
    }
}