package com.iopsdesk.module.access.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.common.BusinessException;
import com.iopsdesk.common.ErrorCode;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.module.access.entity.AccessApprover;
import com.iopsdesk.module.access.mapper.AccessApproverMapper;
import com.iopsdesk.module.menu.entity.MenuPermission;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 审批人名单：逐人指定，与 OWNER_GROUP 解耦（设计 §5.2）。
 * 三种范围从窄到宽：GROUP → ZONE → ALL。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccessApproverService {

    private final AccessApproverMapper accessApproverMapper;
    private final AccessEvaluator accessEvaluator;

    public boolean isApprover(String username, String menuKey) {
        return scopeOf(username, menuKey) != null;
    }

    /** PRIMARY = 归属组审批人；FALLBACK = 仅通过 ZONE/ALL 兜底；null = 无权审批。 */
    public String scopeOf(String username, String menuKey) {
        if (menuKey == null) {
            return null;
        }
        return scopesOf(username, List.of(menuKey)).get(norm(menuKey));
    }

    /** 该菜单的归属组是否已配置 GROUP 范围审批人（用于把 fallback 从 IT 视线中过滤掉）。 */
    public boolean hasPrimaryApprover(String menuKey) {
        return menuKey != null && menusWithPrimaryApprover(List.of(menuKey)).contains(norm(menuKey));
    }

    /**
     * 该菜单归属组（OWNER_GROUP）下的全部 GROUP 范围审批人。
     * 与 {@link #menusWithPrimaryApprover} 的差别：返回名单而非布尔值，
     * 供审批时判断"归属组是否还有人能批"，避免兜底审批人越过 primary 直接批单（设计 §5.2.1）。
     */
    public Set<String> primaryApprovers(String menuKey) {
        Set<String> result = new HashSet<>();
        String key = norm(menuKey);
        if (key == null) {
            return result;
        }
        MenuPermission menu = menusByKey().get(key);
        String ownerGroup = menu == null ? null : norm(menu.getOwnerGroup());
        if (ownerGroup == null) {
            return result;
        }
        listEnabled(new LambdaQueryWrapper<>()).stream()
                .filter(a -> "GROUP".equalsIgnoreCase(a.getScopeType()))
                .filter(a -> ownerGroup.equalsIgnoreCase(norm(a.getScopeId())))
                .map(a -> norm(a.getUsername()))
                .filter(u -> u != null)
                .forEach(result::add);
        return result;
    }

    /**
     * 批量求 scope：菜单从 {@link AccessEvaluator#menus()} 的缓存读取，审批人名单只查一次，
     * 供 inbox 避免 N+1（复查 P1-13）。
     */
    public Map<String, String> scopesOf(String username, Collection<String> menuKeys) {
        Map<String, String> result = new HashMap<>();
        if (username == null || menuKeys == null || menuKeys.isEmpty()) {
            return result;
        }
        String user = username.trim().toUpperCase(Locale.ROOT);
        List<AccessApprover> approvers = listEnabled(new LambdaQueryWrapper<>());
        Map<String, MenuPermission> menus = menusByKey();
        for (String rawKey : menuKeys) {
            String key = norm(rawKey);
            MenuPermission menu = key == null ? null : menus.get(key);
            if (menu == null) {
                continue;
            }
            String ownerGroup = norm(menu.getOwnerGroup());
            if (hasApprover(approvers, "GROUP", ownerGroup, user)) {
                result.put(key, "PRIMARY");
            } else if (hasApprover(approvers, "ZONE", norm(menu.getZone()), user)
                    || hasApprover(approvers, "ALL", "*", user)) {
                result.put(key, "FALLBACK");
            }
        }
        return result;
    }

    /**
     * 该审批人能处理的全部菜单键（已按 PRIMARY / FALLBACK 规则过滤）。
     * 供 inbox 把审批范围下推到 SQL，避免「先全量分页再内存过滤」导致后续页漏单（B-13）。
     */
    public Set<String> approvableMenuKeys(String username) {
        Set<String> result = new HashSet<>();
        if (username == null || username.isBlank()) {
            return result;
        }
        List<String> keys = accessEvaluator.menus().stream()
                .map(MenuPermission::getMenuKey)
                .filter(key -> key != null && !key.isBlank())
                .toList();
        Map<String, String> scopes = scopesOf(username, keys);
        Set<String> withPrimary = menusWithPrimaryApprover(keys);
        scopes.forEach((key, scope) -> {
            if ("FALLBACK".equals(scope) && withPrimary.contains(key)) {
                return;
            }
            result.add(key);
        });
        return result;
    }

    /** 批量判断哪些菜单已经配置了归属组审批人。 */
    public Set<String> menusWithPrimaryApprover(Collection<String> menuKeys) {
        Set<String> result = new HashSet<>();
        if (menuKeys == null || menuKeys.isEmpty()) {
            return result;
        }
        List<AccessApprover> approvers = listEnabled(new LambdaQueryWrapper<>());
        Map<String, MenuPermission> menus = menusByKey();
        for (String rawKey : menuKeys) {
            String key = norm(rawKey);
            MenuPermission menu = key == null ? null : menus.get(key);
            if (menu != null && hasApprover(approvers, "GROUP", norm(menu.getOwnerGroup()), null)) {
                result.add(key);
            }
        }
        return result;
    }

    private Map<String, MenuPermission> menusByKey() {
        Map<String, MenuPermission> menus = new HashMap<>();
        for (MenuPermission menu : accessEvaluator.menus()) {
            String key = norm(menu.getMenuKey());
            if (key != null) {
                menus.put(key, menu);
            }
        }
        return menus;
    }

    private boolean hasApprover(List<AccessApprover> approvers, String scopeType,
                                String scopeId, String username) {
        if (scopeId == null || scopeId.isBlank()) {
            return false;
        }
        return approvers.stream()
                .filter(a -> scopeType.equalsIgnoreCase(a.getScopeType()))
                .filter(a -> scopeId.equalsIgnoreCase(norm(a.getScopeId())))
                .filter(a -> username == null || username.equalsIgnoreCase(norm(a.getUsername())))
                .anyMatch(a -> Boolean.TRUE.equals(a.getEnabled()));
    }

    private String norm(String value) {
        return TextNormalizer.upper(value);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addApprover(String scopeType, String scopeId, String username, String remark) {
        String user = username.trim().toUpperCase(Locale.ROOT);
        AccessApprover existing = accessApproverMapper.selectOne(
                new LambdaQueryWrapper<AccessApprover>()
                        .eq(AccessApprover::getScopeType, scopeType)
                        .eq(AccessApprover::getScopeId, scopeId)
                        .eq(AccessApprover::getUsername, user));
        if (existing != null) {
            existing.setEnabled(true);
            existing.setRemark(remark);
            accessApproverMapper.updateById(existing);
        } else {
            AccessApprover approver = new AccessApprover();
            approver.setScopeType(scopeType);
            approver.setScopeId(scopeId);
            approver.setUsername(user);
            approver.setEnabled(true);
            approver.setRemark(remark);
            accessApproverMapper.insert(approver);
        }
        log.info("添加审批人 scopeType={} scopeId={} username={}", scopeType, scopeId, user);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addApprovers(String scopeType, String scopeId, Collection<String> usernames, String remark) {
        if (usernames != null) {
            usernames.stream()
                    .filter(u -> u != null && !u.isBlank())
                    .forEach(u -> addApprover(scopeType, scopeId, u, remark));
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeApprover(Long id) {
        if (accessApproverMapper.selectById(id) == null) {
            throw new BusinessException(ErrorCode.RECORD_NOT_FOUND, "审批人不存在");
        }
        accessApproverMapper.deleteById(id);
        log.info("移除审批人 id={}", id);
    }

    public List<AccessApprover> listApprovers(String scopeType, String scopeId) {
        LambdaQueryWrapper<AccessApprover> qw = new LambdaQueryWrapper<>();
        if (scopeType != null && !scopeType.isBlank()) {
            qw.eq(AccessApprover::getScopeType, scopeType);
        }
        if (scopeId != null && !scopeId.isBlank()) {
            qw.eq(AccessApprover::getScopeId, scopeId);
        }
        return listEnabled(qw);
    }

    public List<AccessApprover> listAllApprovers() {
        return listEnabled(new LambdaQueryWrapper<>());
    }

    private List<AccessApprover> listEnabled(LambdaQueryWrapper<AccessApprover> qw) {
        qw.eq(AccessApprover::getEnabled, true)
                .orderByAsc(AccessApprover::getScopeType, AccessApprover::getScopeId,
                        AccessApprover::getUsername);
        return accessApproverMapper.selectList(qw);
    }

}