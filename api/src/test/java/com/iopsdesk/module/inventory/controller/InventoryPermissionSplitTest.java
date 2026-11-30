package com.iopsdesk.module.inventory.controller;

import com.iopsdesk.common.PageQuery;
import com.iopsdesk.common.constants.MenuKeys;
import com.iopsdesk.module.inventory.dto.InventoryCreateDTO;
import com.iopsdesk.module.inventory.dto.InventoryUpdateDTO;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.access.prepost.PreAuthorize;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * C15 回归：库存读走可见的 INVENTORY_QUERY，写走隐藏的 INVENTORY_MANAGE。
 * <p>
 * 这两个键很容易在后续改动里被“顺手统一”，所以用注解断言把拆分钉死；
 * 启动巡检只能保证键存在，保证不了读写用的是不同的键。
 */
class InventoryPermissionSplitTest {

    private static String expression(String method, Class<?>... parameterTypes) throws NoSuchMethodException {
        PreAuthorize annotation = InventoryController.class
                .getMethod(method, parameterTypes)
                .getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, method + " 必须声明 @PreAuthorize");
        return annotation.value();
    }

    @Test
    void readEndpointsUseVisibleQueryKey() throws Exception {
        assertEquals("@access.canView('INVENTORY_QUERY')",
                expression("page", PageQuery.class, String.class, String.class, String.class));
        assertEquals("@access.canView('INVENTORY_QUERY')", expression("get", Long.class));
    }

    @Test
    void writeEndpointsUseHiddenManageKey() throws Exception {
        assertEquals("@access.canUse('INVENTORY_MANAGE')",
                expression("create", InventoryCreateDTO.class));
        assertEquals("@access.canUse('INVENTORY_MANAGE')",
                expression("update", Long.class, InventoryUpdateDTO.class));
        assertEquals("@access.canUse('INVENTORY_MANAGE')", expression("delete", Long.class));
    }

    @Test
    void hiddenKeyIsRegisteredAndCreatedIdempotently() throws IOException {
        assertTrue(MenuKeys.contains(MenuKeys.INVENTORY_MANAGE));
        assertTrue(MenuKeys.contains(MenuKeys.INVENTORY_QUERY));

        String sql;
        try (var in = new ClassPathResource(
                "db/migration/common/C15__inventory_manage_permission.sql").getInputStream()) {
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        // 迁移只增不改：重复执行必须无害，且不能出现删除语句
        assertTrue(sql.contains("INSERT IGNORE INTO MENU_PERMISSION"), "C15 必须使用 INSERT IGNORE 保证幂等");
        assertTrue(sql.contains("'INVENTORY_MANAGE'"));
        assertTrue(sql.toUpperCase().indexOf("DELETE FROM") < 0, "C15 不应包含删除语句");
    }
}
