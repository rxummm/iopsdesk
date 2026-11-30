package com.iopsdesk.module.access.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.common.constants.AccessConst;
import com.iopsdesk.module.access.dto.BatchGrantDTO;
import com.iopsdesk.module.access.entity.AccessGrant;
import com.iopsdesk.module.access.mapper.AccessGrantMapper;
import com.iopsdesk.module.audit.AuditActions;
import com.iopsdesk.module.audit.AuditContext;
import com.iopsdesk.module.audit.service.AuditLogService;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 所有授权变更的唯一入口（设计 §8.1）：校验 → 写库 → 写审计 → 失效缓存。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccessGrantService {

    private final AccessGrantMapper accessGrantMapper;
    private final MenuPermissionMapper menuPermissionMapper;
    private final AccessEvaluator accessEvaluator;
    private final PermissionCacheService permissionCacheService;
    private final AuditLogService auditLogService;

    public List<AccessGrant> listGrants(String subjectType, String subjectId, String menuKey) {
        LambdaQueryWrapper<AccessGrant> qw = new LambdaQueryWrapper<>();
        if (subjectType != null && !subjectType.isBlank()) {
            qw.eq(AccessGrant::getSubjectType, subjectType.trim().toUpperCase(Locale.ROOT));
        }
        if (subjectId != null && !subjectId.isBlank()) {
            qw.eq(AccessGrant::getSubjectId, subjectId.trim().toUpperCase(Locale.ROOT));
        }
        if (menuKey != null && !menuKey.isBlank()) {
            qw.eq(AccessGrant::getMenuKey, menuKey.trim().toUpperCase(Locale.ROOT));
        }
        qw.orderByDesc(AccessGrant::getUpdateTime);
        return accessGrantMapper.selectList(qw);
    }

    public List<AccessGrant> grantsByMenu(String menuKey) {
        return listGrants(null, null, menuKey);
    }

    /**
     * 批量直授/封禁。一次事务写 N 行；同一个 (主体, 菜单) 只更新，不重复插。
     * 运维区菜单只允许 SOURCE=ADMIN，这里管理员操作正好满足。
     */
    @Transactional(rollbackFor = Exception.class)
    public int batchGrant(BatchGrantDTO dto, String operator) {
        if (!accessEvaluator.isAdmin(operator)) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "仅管理员可变更授权");
        }
        // 先一次性校验全部菜单键：任何非法键（不存在 / 目录节点）在写库前就报错，
        // 避免"批量写到一半才失败"造成用户以为部分成功的错觉。
        Map<String, MenuPermission> menus = validateMenuKeys(dto.getMenuKeys());
        List<String> subjects = normalizeSubjects(dto.getSubjectIds());
        List<String> menuKeys = normalizeMenuKeys(dto.getMenuKeys());
        if (subjects.isEmpty() || menuKeys.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "主体与菜单键不能同时为空");
        }
        if ((long) subjects.size() * menuKeys.size() > 500) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "单次批量授权不能超过 500 个（主体×菜单）组合");
        }
        // 预加载现有行：避免每个组合都 selectOne 一次（N×M 查询）
        Map<String, AccessGrant> existing = preloadExisting(
                dto.getSubjectType().toUpperCase(Locale.ROOT), subjects, menuKeys);
        LocalDateTime expireAt = parseExpireAt(dto.getExpireAt());
        int changed = 0;
        for (String subject : subjects) {
            for (String menuKey : menuKeys) {
                String action = upsert(dto.getSubjectType().toUpperCase(Locale.ROOT), subject, menuKey,
                        dto.getCap().toUpperCase(Locale.ROOT), AccessConst.SOURCE_ADMIN, dto.getReason(),
                        expireAt, operator, menus.get(menuKey),
                        existing.get(grantKey(subject, menuKey)));
                // 只有真正新增/改写才计数，重复授权与"无变化"不计入（复查 P3-4）
                if (!UNCHANGED.equals(action)) {
                    changed++;
                }
            }
        }
        permissionCacheService.invalidateAccessAfterCommit();
        // 审计由 AdminAccessController 的 @AuditLog 统一落库，这里只补充业务细节
        AuditContext.detail("subjectType=%s subjects=%s menus=%s cap=%s expireAt=%s",
                dto.getSubjectType(), dto.getSubjectIds(), dto.getMenuKeys(), dto.getCap(), expireAt);
        log.info("批量授权完成 operator={} count={}", operator, changed);
        return changed;
    }

    /** 菜单被删除时，把指向它的授权置为 REVOKED（保留历史，不物理删）。 */
    @Transactional(rollbackFor = Exception.class)
    public void revokeByMenu(String menuKey) {
        List<AccessGrant> grants = listGrants(null, null, menuKey);
        for (AccessGrant grant : grants) {
            grant.setStatus(AccessConst.STATUS_REVOKED);
            grant.setUpdateTime(LocalDateTime.now());
            accessGrantMapper.updateById(grant);
        }
        permissionCacheService.invalidateAccessAfterCommit();
        // 删除菜单由管理员触发，但本次调用链没有 @AuditLog 方法，仍需显式记一条
        auditLogService.record(null, AuditActions.OPERATOR_SYSTEM, AuditActions.GRANT_REVOKE_BY_MENU,
                menuKey, null, AuditActions.RESULT_SUCCESS, "count=" + grants.size());
    }

    /** 撤销 = STATUS置 REVOKED 并保留行；不等于封禁（CAP=NONE）。 */
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long id, String operator) {
        if (!accessEvaluator.isAdmin(operator)) {
            throw new BusinessException(ErrorCode.NO_PERMISSION, "仅管理员可撤销授权");
        }
        AccessGrant grant = accessGrantMapper.selectById(id);
        if (grant == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "授权项不存在: " + id);
        }
        String oldValue = grant.getCap() + "/" + grant.getStatus();
        grant.setStatus(AccessConst.STATUS_REVOKED);
        grant.setUpdateTime(LocalDateTime.now());
        accessGrantMapper.updateById(grant);
        permissionCacheService.invalidateAccessAfterCommit();
        // 审计由 AdminAccessController 的 @AuditLog 统一落库，这里只补充业务细节
        AuditContext.detail("subject=%s/%s old=%s new=%s", grant.getSubjectType(),
                grant.getSubjectId(), oldValue, AccessConst.STATUS_REVOKED);
        log.info("授权已撤销 id={} operator={}", id, operator);
    }

    private static final String INSERTED = "INSERT";
    private static final String UPDATED = "UPDATE";
    private static final String UNCHANGED = "UNCHANGED";

    /** 批量授权前置校验：菜单必须存在且为 MENU 叶子（'*' 通配交由 upsert 判定主体/来源）。 */
    private Map<String, MenuPermission> validateMenuKeys(List<String> rawMenuKeys) {
        Set<String> keys = new LinkedHashSet<>();
        for (String rawMenu : rawMenuKeys) {
            String menuKey = rawMenu == null ? "" : rawMenu.trim().toUpperCase(Locale.ROOT);
            if (!menuKey.isEmpty() && !AccessConst.WILDCARD.equals(menuKey)) {
                keys.add(menuKey);
            }
        }
        Map<String, MenuPermission> menus = new HashMap<>();
        if (keys.isEmpty()) {
            return menus;
        }
        // 一次 IN 查询取回全部菜单，避免 M 个菜单键做 M 次 selectById
        Map<String, MenuPermission> loaded = new HashMap<>();
        for (MenuPermission menu : menuPermissionMapper.selectBatchIds(keys)) {
            loaded.put(TextNormalizer.upperOrEmpty(menu.getMenuKey()), menu);
        }
        for (String menuKey : keys) {
            MenuPermission menu = loaded.get(menuKey);
            if (menu == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "菜单不存在: " + menuKey);
            }
            if (!AccessConst.MENU_TYPE_MENU.equalsIgnoreCase(menu.getMenuType())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "只能对 MENU 叶子菜单授权，目录节点不可授权: " + menuKey);
            }
            menus.put(menuKey, menu);
        }
        return menus;
    }

    private List<String> normalizeSubjects(List<String> rawSubjects) {
        Set<String> result = new LinkedHashSet<>();
        for (String raw : rawSubjects) {
            String subject = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
            if (!subject.isEmpty()) {
                result.add(subject);
            }
        }
        return List.copyOf(result);
    }

    private List<String> normalizeMenuKeys(List<String> rawMenuKeys) {
        Set<String> result = new LinkedHashSet<>();
        for (String raw : rawMenuKeys) {
            String menuKey = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
            if (!menuKey.isEmpty()) {
                result.add(menuKey);
            }
        }
        return List.copyOf(result);
    }

    private Map<String, AccessGrant> preloadExisting(String subjectType, List<String> subjects,
                                                     List<String> menuKeys) {
        Map<String, AccessGrant> result = new HashMap<>();
        if (subjects.isEmpty() || menuKeys.isEmpty()) {
            return result;
        }
        List<AccessGrant> rows = accessGrantMapper.selectList(new LambdaQueryWrapper<AccessGrant>()
                .eq(AccessGrant::getSubjectType, subjectType)
                .in(AccessGrant::getSubjectId, subjects)
                .in(AccessGrant::getMenuKey, menuKeys));
        for (AccessGrant row : rows) {
            result.put(grantKey(row.getSubjectId(), row.getMenuKey()), row);
        }
        return result;
    }

    private String grantKey(String subject, String menuKey) {
        return TextNormalizer.upperOrEmpty(subject) + "|" + TextNormalizer.upperOrEmpty(menuKey);
    }

    /**
     * 写入一行授权，返回实际动作（INSERT / UPDATE / UNCHANGED）。
     * UNCHANGED 表示目标状态与现有行完全一致，此时不写库、不写审计，避免无意义变更。
     */
    private String upsert(String subjectType, String subjectId, String menuKey, String cap,
                          String source, String reason, LocalDateTime expireAt, String operator,
                          MenuPermission menu, AccessGrant existing) {
        // 写入层必须与求值层对齐（设计 §3.1 / 复查 P1-6）：
        // USER 可用三值；GROUP 只能提升/可见（组级 NONE 会被 max 吃掉，写了也无效）；
        // EVERYONE 只支持 VIEW，且主体固定为 '*'。
        if (!AccessConst.SUBJECT_USER.equals(subjectType) && !AccessConst.SUBJECT_GROUP.equals(subjectType)
                && !AccessConst.SUBJECT_EVERYONE.equals(subjectType)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "subjectType 只能是 USER / GROUP / EVERYONE");
        }
        Set<String> allowedCaps = switch (subjectType) {
            case AccessConst.SUBJECT_USER ->
                    Set.of(AccessConst.CAP_USE, AccessConst.CAP_VIEW, AccessConst.CAP_NONE);
            case AccessConst.SUBJECT_GROUP -> Set.of(AccessConst.CAP_USE, AccessConst.CAP_VIEW);
            default -> Set.of(AccessConst.CAP_VIEW);
        };
        if (!allowedCaps.contains(cap)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    subjectType + " 不支持 CAP=" + cap + "，允许值: " + allowedCaps);
        }
        if (AccessConst.SUBJECT_EVERYONE.equals(subjectType) && !AccessConst.WILDCARD.equals(subjectId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "EVERYONE 的主体必须为 '*'");
        }
        if (AccessConst.WILDCARD.equals(menuKey)) {
            if (!AccessConst.SUBJECT_USER.equals(subjectType) || !AccessConst.SOURCE_ADMIN.equals(source)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "通配菜单仅允许 USER + ADMIN");
            }
        } else {
            if (menu == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "菜单不存在: " + menuKey);
            }
            // 目录节点没有"使用/可见"语义（可见性由其子菜单反向传播），对它授权既无效也污染数据。
            if (!AccessConst.MENU_TYPE_MENU.equalsIgnoreCase(menu.getMenuType())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST,
                        "只能对 MENU 叶子菜单授权，目录节点不可授权: " + menuKey);
            }
            if (AccessConst.ZONE_OPS.equalsIgnoreCase(menu.getZone())) {
                if (AccessConst.SUBJECT_EVERYONE.equals(subjectType)) {
                    throw new BusinessException(ErrorCode.NO_PERMISSION, "运维区不支持全员授权");
                }
                if (!AccessConst.SOURCE_ADMIN.equals(source)) {
                    throw new BusinessException(ErrorCode.NO_PERMISSION, "运维区菜单只能由管理员直授");
                }
            }
        }

        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            AccessGrant grant = new AccessGrant();
            grant.setSubjectType(subjectType);
            grant.setSubjectId(subjectId);
            grant.setMenuKey(menuKey);
            grant.setCap(cap);
            grant.setSource(source);
            grant.setStatus(AccessConst.STATUS_ACTIVE);
            grant.setReason(reason);
            grant.setApprovedBy(operator);
            grant.setRequestedBy(operator);
            grant.setEffectiveFrom(now);
            grant.setExpireAt(expireAt);
            grant.setCreateTime(now);
            grant.setUpdateTime(now);
            accessGrantMapper.insert(grant);
            return INSERTED;
        }
        boolean same = cap.equalsIgnoreCase(existing.getCap())
                && source.equalsIgnoreCase(existing.getSource())
                && AccessConst.STATUS_ACTIVE.equalsIgnoreCase(existing.getStatus())
                && Objects.equals(expireAt, existing.getExpireAt());
        if (same) {
            return UNCHANGED;
        }
        String oldValue = existing.getCap() + "/" + existing.getStatus();
        existing.setCap(cap);
        existing.setSource(source);
        existing.setStatus(AccessConst.STATUS_ACTIVE);
        existing.setReason(reason);
        existing.setApprovedBy(operator);
        existing.setEffectiveFrom(now);
        existing.setExpireAt(expireAt);
        existing.setUpdateTime(now);
        accessGrantMapper.updateById(existing);
        // 行级变更（含批量授权内部逐行）没有对应的 @AuditLog 方法，仍需显式记一条
        auditLogService.record(null, operator, AuditActions.GRANT_UPDATE, menuKey, null,
                AuditActions.RESULT_SUCCESS,
                String.format("subject=%s/%s old=%s new=%s/%s", subjectType, subjectId,
                        oldValue, cap, AccessConst.STATUS_ACTIVE));
        return UPDATED;
    }

    private LocalDateTime parseExpireAt(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "expireAt 格式应为 ISO-8601，例如 2026-12-31T23:59:59");
        }
    }
}