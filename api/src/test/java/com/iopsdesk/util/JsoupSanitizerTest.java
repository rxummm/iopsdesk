package com.iopsdesk.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsoupSanitizerTest {

    private final JsoupSanitizer sanitizer = new JsoupSanitizer();

    @Test
    void removesScriptAndJavascriptProtocol() {
        String html = "<p>订单备注</p><script>alert(1)</script>"
                + "<a href=\"javascript:alert(2)\">危险链接</a>"
                + "<a href=\"https://example.com\">安全链接</a>";

        String cleaned = sanitizer.sanitize(html);

        assertFalse(cleaned.contains("<script"));
        assertFalse(cleaned.contains("javascript"));
        assertTrue(cleaned.contains("订单备注"));
        assertTrue(cleaned.contains("https://example.com"));
    }
}
