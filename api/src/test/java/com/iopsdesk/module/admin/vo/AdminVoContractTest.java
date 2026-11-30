package com.iopsdesk.module.admin.vo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iopsdesk.module.access.entity.AccessApprover;
import com.iopsdesk.module.access.entity.AccessGrant;
import com.iopsdesk.module.access.vo.AccessApproverVO;
import com.iopsdesk.module.access.vo.AccessGrantVO;
import com.iopsdesk.module.menu.entity.MenuPermission;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M-10 回归：管理接口从实体换成 VO 后，JSON 字段名必须与前端现有读取的完全一致。
 * 只加字段是兼容的，改名或漏字段会在这里失败。
 */
class AdminVoContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    private static JsonNode json(Object value) {
        return MAPPER.valueToTree(value);
    }

    private static Set<String> keys(JsonNode node) {
        Set<String> names = new TreeSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static MenuPermission menu() {
        MenuPermission menu = new MenuPermission();
        menu.setMenuKey("INVENTORY_MANAGE");
        menu.setMenuName("库存维护");
        menu.setSortOrder(23);
        menu.setParentKey("INVENTORY");
        menu.setMenuType("MENU");
        menu.setRouteName("inventory-manage");
        menu.setIcon("Edit");
        menu.setEnabled(true);
        menu.setVisible(false);
        menu.setPath("/inventory");
        menu.setComponent("inventory-manage");
        menu.setZone("WORK");
        menu.setOwnerGroup("GRPINV");
        return menu;
    }

    @Test
    void menuAdminVoKeepsMenuManageFields() {
        MenuAdminVO vo = MenuAdminVO.from(menu());
        JsonNode node = json(vo);

        assertEquals(Set.of("menuKey", "menuName", "sortOrder", "parentKey", "menuType",
                "routeName", "icon", "enabled", "visible", "path", "component", "zone",
                "ownerGroup"), keys(node));
        assertEquals("INVENTORY_MANAGE", node.get("menuKey").asText());
        assertEquals(false, node.get("visible").asBoolean());
        assertEquals(true, node.get("enabled").asBoolean());
        assertEquals(23, node.get("sortOrder").asInt());
    }

    @Test
    void accessGrantVoKeepsPermissionManageFields() {
        AccessGrant grant = new AccessGrant();
        grant.setId(7L);
        grant.setSubjectType("GROUP");
        grant.setSubjectId("GRPINV");
        grant.setMenuKey("INVENTORY_MANAGE");
        grant.setCap("USE");
        grant.setSource("BASELINE");
        grant.setStatus("ACTIVE");
        grant.setReason("库存组默认维护权限");
        grant.setRequestedBy("SYSTEM");
        grant.setApprovedBy("SYSTEM");
        grant.setEffectiveFrom(LocalDateTime.of(2026, 1, 1, 0, 0));
        grant.setExpireAt(LocalDateTime.of(2026, 12, 31, 23, 59, 59));
        grant.setCreateTime(LocalDateTime.of(2026, 1, 1, 0, 0));
        grant.setUpdateTime(LocalDateTime.of(2026, 1, 2, 0, 0));

        JsonNode node = json(AccessGrantVO.from(grant));

        assertEquals(Set.of("id", "subjectType", "subjectId", "menuKey", "cap", "source",
                "status", "reason", "requestedBy", "approvedBy", "effectiveFrom", "expireAt",
                "createTime", "updateTime"), keys(node));
        assertEquals(7L, node.get("id").asLong());
        assertEquals("ACTIVE", node.get("status").asText());
        // 未配置全局格式时 LocalDateTime 按数组序列化，这里只关心字段确实存在且有值
        assertEquals(2026, node.get("expireAt").get(0).asInt());
        assertEquals(12, node.get("expireAt").get(1).asInt());
        assertEquals(31, node.get("expireAt").get(2).asInt());
    }

    @Test
    void accessApproverVoKeepsApproverTableFields() {
        AccessApprover approver = new AccessApprover();
        approver.setId(3L);
        approver.setScopeType("GROUP");
        approver.setScopeId("GRPINV");
        approver.setUsername("INV1");
        approver.setEnabled(true);
        approver.setRemark("库存组审批人");

        JsonNode node = json(AccessApproverVO.from(approver));

        assertEquals(Set.of("id", "scopeType", "scopeId", "username", "enabled", "remark"),
                keys(node));
        assertEquals("GRPINV", node.get("scopeId").asText());
        assertEquals(true, node.get("enabled").asBoolean());
    }

    @Test
    void nullEntityMapsToNullInsteadOfEmptyObject() {
        assertNull(MenuAdminVO.from(null));
        assertNull(AccessGrantVO.from(null));
        assertNull(AccessApproverVO.from(null));
    }
}
