package com.iopsdesk.common;

import java.util.List;
import java.util.Locale;

/**
 * 统一字符串规范化：菜单键 / 用户名 / 用户组 / 区域 / 能力 / 状态的比对都必须走这里。
 * 此前各处各自实现 trim().toUpperCase()，已经出现行为漂移
 * （MenuPermissionServiceImpl 只 trim 不转大写），统一后再改规则只改一处。
 */
public final class TextNormalizer {

    private TextNormalizer() {
    }

    /** 去空白并转大写；空白输入返回 null。 */
    public static String upper(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    /** 去空白并转大写；空白输入返回空串（用于不接受 null 的参数位置）。 */
    public static String upperOrEmpty(String value) {
        return value == null || value.isBlank() ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    /** 去空白但保留大小写；空白输入返回 null。 */
    public static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 批量规范化：丢弃空值、去重、排序；null 输入返回空列表。 */
    public static List<String> upperList(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .sorted()
                .toList();
    }
}