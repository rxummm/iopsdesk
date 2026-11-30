package com.iopsdesk.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.iopsdesk.common.TextNormalizer;
import com.iopsdesk.common.constants.AccessConst;
import com.iopsdesk.common.constants.MenuKeys;
import com.iopsdesk.config.datasource.As400Servers;
import com.iopsdesk.config.datasource.ServerContextHolder;
import com.iopsdesk.module.access.entity.AccessApprover;
import com.iopsdesk.module.access.entity.AccessGrant;
import com.iopsdesk.module.access.entity.AccessRequest;
import com.iopsdesk.module.access.mapper.AccessApproverMapper;
import com.iopsdesk.module.access.mapper.AccessGrantMapper;
import com.iopsdesk.module.access.mapper.AccessRequestMapper;
import com.iopsdesk.module.menu.entity.MenuPermission;
import com.iopsdesk.module.menu.mapper.MenuPermissionMapper;
import com.iopsdesk.module.menu.service.GroupQueryService;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 权限一致性巡检（设计 §8.3）。结构性错误拒绝启动；运营性问题只告警。
 * <p>
 * 菜单/权限/审批表已按 LPAR 下沉，因此要逐台巡检：
 *  - 默认 LPAR 结构异常 → 拒绝启动（保证开发/演示基线可用）；
 *  - 其余 LPAR 结构异常 → 只告警，避免一台演示库的脏数据把整个服务拖死。
 * 代码层面的问题（注解写错、引用了不存在的菜单键）与 LPAR 无关，只校验一次。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 200)
@RequiredArgsConstructor
public class PermissionConsistencyChecker implements ApplicationRunner {

    // 菜单键允许数字（如 AS400_OPS），早期写成 [A-Z_]+ 会把这类键误判为非法表达式
    private static final Pattern USE_KEY =
            Pattern.compile("@access\\.(?:canUse|canView)\\('([A-Z0-9_]+)'\\)");
    private static final Set<String> ROOTS = MenuKeys.ROOTS;
    /** 这几个控制器按设计允许匿名或只做登录兜底，不需要方法级数据权限注解 */
    private static final Set<String> PUBLIC_CONTROLLERS =
            Set.of("AuthController", "MenuController", "BasicErrorController", "ServerController");

    private final List<RequestMappingHandlerMapping> handlerMappings;
    private final MenuPermissionMapper menuPermissionMapper;
    private final AccessGrantMapper accessGrantMapper;
    private final AccessApproverMapper accessApproverMapper;
    private final AccessRequestMapper accessRequestMapper;
    private final GroupQueryService groupQueryService;
    private final As400Servers servers;

    @Override
    public void run(@Nullable ApplicationArguments args) {
        Set<String> usedKeys = collectAnnotatedKeys();

        // 与数据库迁移同一套分级：默认 LPAR 的任何异常都拒绝启动，其余 LPAR 连不上时只告警。
        // 这里不仅要拦住“结构错误”（fail 已分级），也要拦住 selectList 直接抛出的连接异常。
        List<String> failedServers = new ArrayList<>();
        for (String server : servers.getServers()) {
            boolean strict = server.equals(servers.getDefaultServer());
            try {
                ServerContextHolder.runWith(server, () -> {
                    checkServer(server, strict, usedKeys);
                    return null;
                });
            } catch (RuntimeException e) {
                if (strict) {
                    throw e;
                }
                failedServers.add(server);
                log.error("权限巡检[{}]未完成，跳过并继续启动（非默认 LPAR）：{}", server, e.getMessage(), e);
            }
        }
        if (!failedServers.isEmpty()) {
            log.error("本次启动有 {} 个 LPAR 权限巡检未完成：{}。这些 LPAR 的菜单/授权可能落后，处理前不要再切流过去。",
                    failedServers.size(), failedServers);
        }
    }

    /** 与数据无关的代码级校验：注解表达式是否合法、是否引用了具体菜单键。 */
    private Set<String> collectAnnotatedKeys() {
        Set<String> usedKeys = new HashSet<>();
        for (RequestMappingHandlerMapping mapping : handlerMappings) {
            for (Map.Entry<?, ?> entry : mapping.getHandlerMethods().entrySet()) {
                if (!(entry.getValue() instanceof HandlerMethod handlerMethod)) {
                    continue;
                }
                PreAuthorize annotation = handlerMethod.getMethodAnnotation(PreAuthorize.class);
                String controller = handlerMethod.getBeanType().getSimpleName();
                if (annotation == null && !handlerMethod.getBeanType().isAnnotationPresent(PreAuthorize.class)) {
                    if (!PUBLIC_CONTROLLERS.contains(controller)) {
                        log.warn("权限巡检：接口 {}#{} 没有 @PreAuthorize，仅靠 SecurityConfig 的登录兜底",
                                controller, handlerMethod.getMethod().getName());
                    }
                    continue;
                }
                if (annotation == null) {
                    continue; // 类级注解（如 isAuthenticated()）由 SecurityConfig 与方法安全共同保证
                }
                String expression = annotation.value();
                Matcher matcher = USE_KEY.matcher(expression);
                boolean found = false;
                while (matcher.find()) {
                    String key = matcher.group(1);
                    // 注解写的是字面量，改键名时最容易漏改这里；未登记直接拒绝启动
                    if (!MenuKeys.contains(key)) {
                        throw new IllegalStateException("@PreAuthorize 引用了未在 MenuKeys 登记的菜单键: "
                                + key + "，拒绝启动");
                    }
                    usedKeys.add(key);
                    found = true;
                }
                // 非 canUse 的 @access. 表达式无法被静态解析，一律视为配置错误；
                // isAuthenticated() 等标准 SpEL 不含 @access.，不受此限制。
                if (expression.contains("@access.") && !found) {
                    throw new IllegalStateException("@PreAuthorize 中的 @access. 表达式必须写成 "
                            + "@access.canUse('KEY') 或 @access.canView('KEY')，当前为: " + expression
                            + "，拒绝启动");
                }
            }
        }
        return usedKeys;
    }

    private void checkServer(String server, boolean strict, Set<String> usedKeys) {
        List<MenuPermission> menus = menuPermissionMapper.selectList(null);
        Map<String, MenuPermission> byKey = new java.util.LinkedHashMap<>();
        menus.forEach(menu -> byKey.put(norm(menu.getMenuKey()), menu));

        // ---- 拒绝启动：三个固定根 ----
        long rootCount = menus.stream()
                .filter(menu -> norm(menu.getParentKey()) == null)
                .filter(menu -> !ROOTS.contains(norm(menu.getMenuKey())))
                .count();
        if (rootCount > 0) {
            fail(strict, "LPAR " + server + " 菜单树存在非法根节点 " + rootCount + " 个");
        }

        // ---- 拒绝启动：父子同 ZONE ----
        for (MenuPermission menu : menus) {
            String parentKey = norm(menu.getParentKey());
            if (parentKey == null) {
                continue;
            }
            MenuPermission parent = byKey.get(parentKey);
            if (parent == null || !norm(menu.getZone()).equals(norm(parent.getZone()))) {
                fail(strict, "LPAR " + server + " 菜单 " + menu.getMenuKey()
                        + " 与父菜单 ZONE 不一致或父菜单不存在");
            }
        }

        // ---- 拒绝启动：@PreAuthorize 只能引用该 LPAR 上存在的叶子菜单键 ----
        for (String key : usedKeys) {
            MenuPermission menu = byKey.get(key);
            if (menu == null) {
                fail(strict, "LPAR " + server + " 缺少 @PreAuthorize 引用的菜单键 " + key);
                continue;
            }
            if (!AccessConst.MENU_TYPE_MENU.equalsIgnoreCase(menu.getMenuType())) {
                fail(strict, "LPAR " + server + " 的 @PreAuthorize 只能引用 MENU 叶子键，发现目录键 " + key);
            }
        }

        List<AccessGrant> allGrants = accessGrantMapper.selectList(null);
        // ---- 告警（非结构性错误）：运维区授权必须来自 ADMIN ----
        // 历史上 WORK→OPS 迁移、手工修库都可能留下非 ADMIN 行；求值层已保证 OPS 只认 ADMIN
        // 来源（见 AccessEvaluator），这里只提示，不把运营数据漂移变成“服务起不来”。
        for (AccessGrant grant : allGrants) {
            if (!AccessConst.STATUS_ACTIVE.equalsIgnoreCase(grant.getStatus())) {
                continue; // REVOKED/EXPIRED 是历史记录，不参与判定
            }
            MenuPermission menu = byKey.get(norm(grant.getMenuKey()));
            if (menu != null && AccessConst.ZONE_OPS.equalsIgnoreCase(menu.getZone())
                    && !AccessConst.SOURCE_ADMIN.equalsIgnoreCase(grant.getSource())) {
                log.error("权限巡检告警[{}]：运维区菜单 {} 存在非 ADMIN 来源授权 (subject={}/{}, source={})，"
                                + "请核对 ACCESS_GRANT 后修正来源或撤销该行",
                        server, grant.getMenuKey(), grant.getSubjectType(), grant.getSubjectId(), grant.getSource());
            }
        }

        // ---- 告警：孤儿授权 ----
        for (AccessGrant grant : allGrants) {
            if (!AccessConst.WILDCARD.equals(grant.getMenuKey()) && !byKey.containsKey(norm(grant.getMenuKey()))) {
                log.warn("权限巡检[{}]：ACCESS_GRANT 指向不存在的菜单 {}", server, grant.getMenuKey());
            }
        }

        // ---- 告警：组名失效 / 审批人配置 ----
        Set<String> knownGroups = new HashSet<>(groupQueryService.allGroups());
        for (AccessGrant grant : allGrants) {
            if (AccessConst.SUBJECT_GROUP.equalsIgnoreCase(grant.getSubjectType()) && !knownGroups.isEmpty()
                    && !knownGroups.contains(norm(grant.getSubjectId()))) {
                log.warn("权限巡检[{}]：ACCESS_GRANT 中的组不存在 {}", server, grant.getSubjectId());
            }
        }
        List<AccessApprover> approvers = accessApproverMapper.selectList(
                new LambdaQueryWrapper<AccessApprover>().eq(AccessApprover::getEnabled, true));
        for (MenuPermission menu : menus) {
            String owner = norm(menu.getOwnerGroup());
            if (owner == null) {
                continue;
            }
            if (!knownGroups.isEmpty() && !knownGroups.contains(owner)) {
                log.warn("权限巡检[{}]：菜单 {} 的 OWNER_GROUP={} 不是有效组", server, menu.getMenuKey(), owner);
            }
            long count = approvers.stream()
                    .filter(a -> AccessConst.SCOPE_TYPE_GROUP.equalsIgnoreCase(a.getScopeType()))
                    .filter(a -> owner.equals(norm(a.getScopeId())))
                    .count();
            if (count == 0) {
                log.warn("权限巡检[{}]：业务域 {} 没有 GROUP 审批人，申请将只有 IT 可批", server, owner);
            } else if (count == 1) {
                log.warn("权限巡检[{}]：业务域 {} 只有 1 名审批人，无备份", server, owner);
            }
        }

        // ---- 告警：长期 PENDING ----
        LocalDateTime threshold = LocalDateTime.now().minusDays(7);
        Long stale = accessRequestMapper.selectCount(new LambdaQueryWrapper<AccessRequest>()
                .eq(AccessRequest::getStatus, AccessConst.STATUS_PENDING)
                .lt(AccessRequest::getCreateTime, threshold));
        if (stale != null && stale > 0) {
            log.warn("权限巡检[{}]：存在 {} 条超过 7 天未处理的申请", server, stale);
        }

        log.info("权限巡检完成[{}]：菜单 {} 个，授权 {} 条，注解菜单键 {}",
                server, menus.size(), allGrants.size(), usedKeys.size());
    }

    /** 默认 LPAR 结构性错误拒绝启动；其余 LPAR 只告警，避免演示库脏数据阻断服务。 */
    private void fail(boolean strict, String message) {
        if (strict) {
            throw new IllegalStateException(message + "，拒绝启动");
        }
        log.error("权限巡检：{}（非默认 LPAR，仅告警）", message);
    }

    private String norm(String value) {
        return TextNormalizer.upper(value);
    }
}