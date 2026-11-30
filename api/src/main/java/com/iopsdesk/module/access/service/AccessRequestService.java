package com.iopsdesk.module.access.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.PageLimits;
import com.iopsdesk.common.PageResult;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.common.constants.AccessConst;
import com.iopsdesk.module.access.entity.AccessGrant;
import com.iopsdesk.module.access.entity.AccessRequest;
import com.iopsdesk.module.access.mapper.AccessGrantMapper;
import com.iopsdesk.module.access.mapper.AccessRequestMapper;
import com.iopsdesk.module.access.vo.AccessRequestVO;
import com.iopsdesk.module.audit.AuditContext;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import com.iopsdesk.module.menu.service.GroupQueryService;
import com.iopsdesk.module.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class AccessRequestService {

    private final AccessRequestMapper accessRequestMapper;
    private final AccessGrantMapper accessGrantMapper;
    private final MenuPermissionMapper menuPermissionMapper;
    private final AccessApproverService accessApproverService;
    private final AccessEvaluator accessEvaluator;
    private final GroupQueryService groupQueryService;
    private final PermissionCacheService permissionCacheService;
    private final NotificationService notificationService;

    @Transactional(rollbackFor = Exception.class)
    public Long submit(String rawUsername, String menuKey, String reason, Integer expireDays) {
        if (rawUsername == null || rawUsername.isBlank()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "未登录，无法提交申请");
        }
        if (reason == null || reason.trim().length() < 10) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "申请理由不得少于 10 个字符");
        }
        String menu = menuKey == null ? "" : menuKey.trim().toUpperCase(Locale.ROOT);
        MenuPermission definition = menuPermissionMapper.selectById(menu);
        if (definition == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "菜单不存在: " + menuKey);
        }
        if (!AccessEvaluator.ZONE_WORK.equalsIgnoreCase(definition.getZone())) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "该菜单不可申请（运维区不可自助申请）");
        }
        // 与 /access/catalog 的过滤条件对齐：目录节点没有"使用"语义，不能作为申请目标。
        if (!AccessConst.MENU_TYPE_MENU.equalsIgnoreCase(definition.getMenuType())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "只能对具体菜单申请权限，目录节点不可申请");
        }

        String user = rawUsername.trim().toUpperCase(Locale.ROOT);
        AccessEvaluator.Evaluation evaluation =
                accessEvaluator.evaluate(user, groupQueryService.queryGroups(user));
        if (evaluation.banned().contains(menu)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该菜单对您已封禁，不可申请");
        }
        if (evaluation.level(menu) >= 2) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该菜单您已有使用权限，无需申请");
        }

        if (findOne(user, menu, AccessConst.STATUS_PENDING) != null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "您对该菜单已有一个待处理申请，请勿重复提交");
        }
        LocalDateTime coolOff = LocalDateTime.now().minusDays(7);
        // 用分页插件取首行（LIMIT 1 是 MySQL 方言，Db2 for i 需 FETCH FIRST）
        AccessRequest recentRejected = accessRequestMapper.selectPage(
                        new Page<>(1, 1, false),
                        new LambdaQueryWrapper<AccessRequest>()
                                .eq(AccessRequest::getUsername, user)
                                .eq(AccessRequest::getMenuKey, menu)
                                .eq(AccessRequest::getStatus, AccessConst.STATUS_REJECTED)
                                .ge(AccessRequest::getDecideTime, coolOff)
                                .orderByDesc(AccessRequest::getDecideTime))
                .getRecords().stream().findFirst().orElse(null);
        if (recentRejected != null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该申请最近已被拒绝，请 7 天后重试");
        }

        AccessRequest request = new AccessRequest();
        request.setUsername(user);
        request.setMenuKey(menu);
        request.setReason(reason.trim());
        request.setExpireDays(expireDays);
        request.setStatus(AccessConst.STATUS_PENDING);
        // C19 起 PENDING_KEY 由应用维护，语义等同于旧的 MySQL 生成列
        request.setPendingKey(pendingKey(user, menu));
        request.setCreateTime(LocalDateTime.now());
        accessRequestMapper.insert(request);

        // 审计由 AccessController 的 @AuditLog 统一落库，这里只补充业务细节
        AuditContext.detail("requestId=%s menuKey=%s expireDays=%s",
                request.getId(), menu, expireDays);
        // 通知归属组审批人（只通知 primary：没有 primary 时不去打扰兑底审批人，避免日常噪音）
        int days = expireDays == null ? 30 : expireDays;
        for (String approver : accessApproverService.primaryApprovers(menu)) {
            notifyAfterCommit(approver, "新的权限申请",
                    user + " 申请 " + menu + " 权限（" + days + " 天）", "INFO", "/access?tab=inbox");
        }
        log.info("权限申请已提交 username={} menuKey={} requestId={}", user, menu, request.getId());
        return request.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long requestId, String rawUsername) {
        AccessRequest request = requireRequest(requestId);
        String user = upper(rawUsername);
        if (!request.getUsername().equalsIgnoreCase(user)) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "只能撤回自己的申请");
        }
        if (!AccessConst.STATUS_PENDING.equalsIgnoreCase(request.getStatus())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "只能撤回待处理的申请");
        }
        // 条件更新：与并发审批/撤回竞争时，只有抢到 PENDING 的一方能写入
        int updated = accessRequestMapper.update(null, new UpdateWrapper<AccessRequest>()
                .eq("ID", requestId).eq("STATUS", AccessConst.STATUS_PENDING)
                .set("STATUS", AccessConst.STATUS_CANCELLED).set("DECIDE_TIME", LocalDateTime.now())
                .set("PENDING_KEY", null));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "申请单已被处理");
        }
        AuditContext.detail("requestId=%s menuKey=%s", requestId, request.getMenuKey());
        log.info("申请单已撤回 requestId={} username={}", requestId, user);
    }

    @Transactional(rollbackFor = Exception.class)
    public void approve(Long requestId, String rawApprover, String note) {
        AccessRequest request = requireRequest(requestId);
        String approver = upper(rawApprover);
        validateDecision(request, approver);

        // N-11：提交后管理员可能把菜单改成 OPS / 停用 / 改成目录，审批时必须复核，
        // 否则会写出永远不生效（或本不该存在）的 SELF 授权并污染审计。
        MenuPermission definition = menuPermissionMapper.selectById(request.getMenuKey());
        if (definition == null
                || !AccessConst.ZONE_WORK.equalsIgnoreCase(definition.getZone())
                || Boolean.FALSE.equals(definition.getEnabled())
                || !AccessConst.MENU_TYPE_MENU.equalsIgnoreCase(definition.getMenuType())) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "该菜单已不可申请，无法批准");
        }

        // 设计 §5.2：审批人本人必须对该菜单 level=2（不能批准自己没有的权限）
        int approverLevel = accessEvaluator.levelOf(approver,
                groupQueryService.queryGroups(approver), request.getMenuKey());
        if (approverLevel < 2) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "您对该菜单没有使用权限，不能批准");
        }

        // 带 STATUS='PENDING' 的条件更新是并发安全阀：双击/两名审批人只有一个能成功
        int updated = accessRequestMapper.update(null, new UpdateWrapper<AccessRequest>()
                .eq("ID", requestId).eq("STATUS", AccessConst.STATUS_PENDING)
                .set("STATUS", AccessConst.STATUS_APPROVED)
                .set("APPROVER", approver)
                .set("APPROVE_NOTE", note)
                .set("DECIDE_TIME", LocalDateTime.now())
                .set("PENDING_KEY", null));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "申请单已被处理");
        }

        // 同事务内写授权：存在个人行则 UPDATE CAP（解除封禁 scenario 6），否则 INSERT。
        // UNIQUE(SUBJECT_TYPE, SUBJECT_ID, MENU_KEY) 保证不会两行并存。
        AccessGrant grant = accessGrantMapper.selectOne(new LambdaQueryWrapper<AccessGrant>()
                .eq(AccessGrant::getSubjectType, AccessConst.SUBJECT_USER)
                .eq(AccessGrant::getSubjectId, request.getUsername())
                .eq(AccessGrant::getMenuKey, request.getMenuKey()));
        LocalDateTime now = LocalDateTime.now();
        if (grant == null) {
            grant = new AccessGrant();
            grant.setSubjectType(AccessConst.SUBJECT_USER);
            grant.setSubjectId(request.getUsername());
            grant.setMenuKey(request.getMenuKey());
            grant.setRequestedBy(request.getUsername());
            grant.setCreateTime(now);
        }
        grant.setCap(AccessConst.CAP_USE);
        grant.setSource(AccessConst.SOURCE_SELF);
        grant.setStatus(AccessConst.STATUS_ACTIVE);
        grant.setReason("审批批准: " + (note == null ? "" : note));
        grant.setApprovedBy(approver);
        grant.setEffectiveFrom(now);
        // 历史数据可能 expireDays 为空；默认 30 天并夹在 1..365
        int expireDays = request.getExpireDays() == null ? 30 : request.getExpireDays();
        grant.setExpireAt(now.plusDays(Math.min(365, Math.max(1, expireDays))));
        grant.setUpdateTime(now);
        if (grant.getId() == null) {
            accessGrantMapper.insert(grant);
        } else {
            accessGrantMapper.updateById(grant);
        }
        accessRequestMapper.update(null, new UpdateWrapper<AccessRequest>()
                .eq("ID", requestId).set("GRANT_ID", grant.getId()));
        request.setGrantId(grant.getId());

        // 事务提交后再失效，避免并发请求在提交前把旧权限重新写回缓存
        permissionCacheService.invalidateAccessAfterCommit();
        AuditContext.detail("requestId=%s applicant=%s grantId=%s",
                requestId, request.getUsername(), grant.getId());
        notifyAfterCommit(request.getUsername(), "权限申请已通过",
                request.getMenuKey() + " 权限已开通，有效期 " + expireDays + " 天", "SUCCESS", "/access?tab=mine");
        log.info("申请单已批准 requestId={} approver={} grantId={}", requestId, approver, grant.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void reject(Long requestId, String rawApprover, String note) {
        AccessRequest request = requireRequest(requestId);
        String approver = upper(rawApprover);
        validateDecision(request, approver);
        if (note == null || note.trim().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "拒绝必须填写理由");
        }
        int updated = accessRequestMapper.update(null, new UpdateWrapper<AccessRequest>()
                .eq("ID", requestId).eq("STATUS", AccessConst.STATUS_PENDING)
                .set("STATUS", AccessConst.STATUS_REJECTED)
                .set("APPROVER", approver)
                .set("APPROVE_NOTE", note.trim())
                .set("DECIDE_TIME", LocalDateTime.now())
                .set("PENDING_KEY", null));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "申请单已被处理");
        }
        AuditContext.detail("requestId=%s applicant=%s", requestId, request.getUsername());
        notifyAfterCommit(request.getUsername(), "权限申请被拒绝",
                request.getMenuKey() + "：" + note.trim(), "WARNING", "/access?tab=mine");
        log.info("申请单已拒绝 requestId={} approver={}", requestId, approver);
    }

    /**
     * 通知在事务提交后发：审批失败时不能留下“已通过”的通知；
     * 通知失败也不能回滚业务（业务已提交），所以单条异常只记日志。
     */
    private void notifyAfterCommit(String username, String title, String content, String type, String link) {
        if (username == null || username.isBlank()) {
            return;
        }
        Runnable task = () -> {
            try {
                notificationService.create(username, title, content, type, link);
            } catch (Exception e) {
                log.warn("通知推送失败 username={} title={}: {}", username, title, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private void validateDecision(AccessRequest request, String approver) {
        if (!AccessConst.STATUS_PENDING.equalsIgnoreCase(request.getStatus())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "申请单已处理，无法重复审批");
        }
        if (request.getUsername().equalsIgnoreCase(approver)) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "审批人不能处理自己的申请");
        }
        if (!accessApproverService.isApprover(approver, request.getMenuKey())) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "您不是该菜单的审批人");
        }
        // 兜底审批人不越位（设计 §5.2.1）：inbox 已把"归属组有人能批"的申请从 fallback 区过滤掉，
        // 这里必须同样拦截直接调接口批单，否则 IT 仍可绕过 primary 处理业务域申请。
        // 例外：申请人本人就是归属组审批人（不能自批）且无备份时，才允许兜底接手。
        if (AccessConst.SCOPE_FALLBACK.equals(accessApproverService.scopeOf(approver, request.getMenuKey()))) {
            Set<String> primary = accessApproverService.primaryApprovers(request.getMenuKey());
            primary.remove(upper(request.getUsername()));
            if (!primary.isEmpty()) {
                throw new BusinessException(ErrorCode.NO_PERMISSION,
                        "该申请应由归属组审批人处理，兜底审批人不越位");
            }
        }
    }

    /** 我的申请：分页返回，同时带 total 供前端翻页。 */
    public PageResult<AccessRequestVO> myRequests(String rawUsername, String status, int page, int size) {
        String user = upper(rawUsername);
        if (user.isBlank()) {
            return new PageResult<>(List.of(), 0, 1, Math.min(PageLimits.MAX_PAGE_SIZE, Math.max(1, size)));
        }
        int pageNo = Math.max(1, page);
        int pageSize = Math.min(PageLimits.MAX_PAGE_SIZE, Math.max(1, size));
        LambdaQueryWrapper<AccessRequest> qw = new LambdaQueryWrapper<>();
        qw.eq(AccessRequest::getUsername, user);
        if (status != null && !status.isBlank()) {
            qw.eq(AccessRequest::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        qw.orderByDesc(AccessRequest::getCreateTime);
        IPage<AccessRequest> paged = accessRequestMapper.selectPage(new Page<>(pageNo, pageSize), qw);
        // 同一申请人的权限只求值一次，避免每行重复查组与授权
        Map<String, AccessEvaluator.Evaluation> cache = new HashMap<>();
        List<AccessRequestVO> list = paged.getRecords().stream()
                .map(r -> toVO(r, null, cache)).toList();
        return new PageResult<>(list, paged.getTotal(), pageNo, pageSize);
    }

    /** 待我审批：primary 区为归属组审批人；fallback 区仅在没有 primary 审批人时才出现（设计 §5.3）。 */
    public PageResult<AccessRequestVO> inbox(String rawApprover) {
        return inbox(rawApprover, 1, PageLimits.MAX_PAGE_SIZE);
    }

    /** 分页版本：菜单与审批人名单批量预加载，避免每行重复查询（复查 P1-13）。 */
    public PageResult<AccessRequestVO> inbox(String rawApprover, int page, int size) {
        String approver = upper(rawApprover);
        List<AccessRequestVO> result = new ArrayList<>();
        int pageNo = Math.max(1, page);
        int pageSize = Math.min(PageLimits.MAX_PAGE_SIZE, Math.max(1, size));
        if (approver.isBlank()) {
            return new PageResult<>(result, 0, pageNo, pageSize);
        }
        // 审批范围必须下推到 SQL：先按 PENDING 分页再在内存里按审批人过滤，
        // 会把「排在后面几页的我的待办」整页丢掉（B-13）。
        Set<String> approvable = accessApproverService.approvableMenuKeys(approver);
        if (approvable.isEmpty()) {
            return new PageResult<>(result, 0, pageNo, pageSize);
        }
        LambdaQueryWrapper<AccessRequest> qw = new LambdaQueryWrapper<AccessRequest>()
                .eq(AccessRequest::getStatus, AccessConst.STATUS_PENDING)
                .in(AccessRequest::getMenuKey, approvable)
                // 自己的申请不进入自己的收件箱（USERNAME 入库时已统一大写）
                .ne(AccessRequest::getUsername, approver)
                .orderByAsc(AccessRequest::getCreateTime);
        IPage<AccessRequest> paged = accessRequestMapper.selectPage(new Page<>(pageNo, pageSize), qw);
        List<AccessRequest> requests = paged.getRecords();
        if (requests.isEmpty()) {
            return new PageResult<>(result, paged.getTotal(), pageNo, pageSize);
        }
        List<String> menuKeys = requests.stream().map(AccessRequest::getMenuKey).toList();
        Map<String, String> scopes = accessApproverService.scopesOf(approver, menuKeys);
        Map<String, AccessEvaluator.Evaluation> cache = new HashMap<>();
        for (AccessRequest request : requests) {
            String scope = scopes.get(upper(request.getMenuKey()));
            if (scope == null) {
                continue;
            }
            result.add(toVO(request, scope, cache));
        }
        return new PageResult<>(result, paged.getTotal(), pageNo, pageSize);
    }

    private AccessRequestVO toVO(AccessRequest request, String scope) {
        return toVO(request, scope, new HashMap<>());
    }

    private AccessRequestVO toVO(AccessRequest request, String scope,
                                 Map<String, AccessEvaluator.Evaluation> cache) {
        AccessRequestVO vo = new AccessRequestVO();
        vo.setId(request.getId());
        vo.setUsername(request.getUsername());
        vo.setMenuKey(request.getMenuKey());
        vo.setReason(request.getReason());
        vo.setExpireDays(request.getExpireDays());
        vo.setStatus(request.getStatus());
        vo.setApprover(request.getApprover());
        vo.setApproveNote(request.getApproveNote());
        vo.setGrantId(request.getGrantId());
        vo.setCreateTime(request.getCreateTime());
        vo.setDecideTime(request.getDecideTime());
        AccessEvaluator.Evaluation evaluation = cache.computeIfAbsent(request.getUsername(),
                username -> accessEvaluator.evaluate(username, groupQueryService.queryGroups(username)));
        vo.setLevel(evaluation.level(request.getMenuKey()));
        vo.setBanned(evaluation.banned().contains(request.getMenuKey()));
        vo.setScope(scope);
        return vo;
    }

    private AccessRequest requireRequest(Long requestId) {
        AccessRequest request = accessRequestMapper.selectById(requestId);
        if (request == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "申请单不存在");
        }
        return request;
    }

    private AccessRequest findOne(String user, String menuKey, String status) {
        // 唯一键 UQ_REQ_PENDING 保证至多一条；这里用分页插件取首行，避免 MySQL 专用 LIMIT 1。
        return accessRequestMapper.selectPage(new Page<>(1, 1, false),
                        new LambdaQueryWrapper<AccessRequest>()
                                .eq(AccessRequest::getUsername, user)
                                .eq(AccessRequest::getMenuKey, menuKey)
                                .eq(AccessRequest::getStatus, status))
                .getRecords().stream().findFirst().orElse(null);
    }

    private String upper(String value) {
        return TextNormalizer.upperOrEmpty(value);
    }

    /** PENDING 唯一键，与 C19 前的生成列表达式一致：USERNAME|MENU_KEY。 */
    static String pendingKey(String username, String menuKey) {
        return username + "|" + menuKey;
    }
}