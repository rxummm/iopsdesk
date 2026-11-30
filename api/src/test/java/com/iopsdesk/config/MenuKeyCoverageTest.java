package com.iopsdesk.config;

import com.iopsdesk.common.constants.MenuKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 启动期巡检是“最后一道闸”：默认 LPAR 缺少注解引用的菜单键时应用会拒绝启动。
 * 把同一套检查搬到构建期，改键名/漏写迁移在 CI 就失败，而不是等发版时起不来。
 * <p>
 * 控制器用 classpath 扫描而不是手工列表——新增 Controller 不会被漏检。
 * 只做“注解 → 迁移”这一个方向：反向缺失（迁移里有、注解暂时没用到）是正常的
 * （隐藏权限键、目录节点、预留菜单）。
 */
class MenuKeyCoverageTest {

    /** 与 PermissionConsistencyChecker 保持同一正则，否则两边结论会不一致。 */
    private static final Pattern USE_KEY =
            Pattern.compile("@access\\.(?:canUse|canView)\\('([A-Z0-9_]+)'\\)");

    @Test
    void everyAnnotatedMenuKeyIsRegisteredAndSeededByMigrations() throws Exception {
        String migrationSql = migrationSql();
        Set<String> usedKeys = new TreeSet<>();

        for (Class<?> controller : controllers()) {
            PreAuthorize classLevel = controller.getAnnotation(PreAuthorize.class);
            if (classLevel != null) {
                collect(classLevel.value(), controller.getSimpleName(), migrationSql, usedKeys);
            }
            for (Method method : controller.getDeclaredMethods()) {
                PreAuthorize methodLevel = method.getAnnotation(PreAuthorize.class);
                if (methodLevel != null) {
                    String where = controller.getSimpleName() + "#" + method.getName();
                    collect(methodLevel.value(), where, migrationSql, usedKeys);
                }
            }
        }

        // 防止扫描/正则被改坏后“一个都没匹配到”也算通过
        assertFalse(usedKeys.isEmpty(), "没有解析到任何 @PreAuthorize 菜单键，检查扫描范围是否失效");
        assertTrue(usedKeys.contains(MenuKeys.SYSTEM), "应当扫描到 SYSTEM 相关接口");
    }

    private List<Class<?>> controllers() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<Class<?>> classes = new java.util.ArrayList<>();
        for (BeanDefinition definition : scanner.findCandidateComponents("com.iopsdesk")) {
            classes.add(Class.forName(definition.getBeanClassName()));
        }
        assertFalse(classes.isEmpty(), "没有扫描到任何 @RestController");
        return classes;
    }

    private void collect(String expression, String where, String migrationSql, Set<String> usedKeys) {
        Matcher matcher = USE_KEY.matcher(expression);
        boolean found = false;
        while (matcher.find()) {
            found = true;
            String key = matcher.group(1);
            usedKeys.add(key);
            assertTrue(MenuKeys.contains(key),
                    where + " 引用了未在 MenuKeys 登记的菜单键: " + key);
            assertTrue(migrationSql.contains("'" + key + "'"),
                    where + " 引用的菜单键 " + key + " 没有出现在任何迁移脚本中，"
                            + "默认 LPAR 启动会被 PermissionConsistencyChecker 拒绝");
        }
        // 与巡检一致：出现 @access. 却解析不出键，说明表达式写法不合规
        assertTrue(found || !expression.contains("@access."),
                where + " 的 @access. 表达式必须写成 @access.canUse('KEY') 或 @access.canView('KEY')，当前为: "
                        + expression);
    }

    /** 把所有迁移脚本拼成一份文本：只要某个库里可能建出该键，就算已覆盖。 */
    private String migrationSql() throws IOException {
        StringBuilder text = new StringBuilder();
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        for (String pattern : List.of("classpath*:db/migration/common/*.sql",
                "classpath*:db/migration/business/*.sql")) {
            for (Resource resource : resolver.getResources(pattern)) {
                try (InputStream in = resource.getInputStream()) {
                    text.append(new String(in.readAllBytes(), StandardCharsets.UTF_8)).append('\n');
                }
            }
        }
        assertFalse(text.isEmpty(), "没有读取到迁移脚本，检查 classpath 资源路径");
        return text.toString();
    }
}
