package com.iopsdesk.util;

import com.iopsdesk.module.auth.security.LoginUser;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * 服务端富文本白名单清洗。禁止用正则过滤 HTML；只靠前端过滤等于没过滤。
 */
@Slf4j
@Component
public class JsoupSanitizer {

    private static final Safelist SAFELIST = Safelist.relaxed()
            .addTags("u", "s", "span", "br")
            .addAttributes("a", "target", "rel")
            .addProtocols("a", "href", "http", "https")
            .removeProtocols("a", "href", "mailto", "ftp");

    public String sanitize(String html) {
        if (html == null || html.isBlank()) {
            return html;
        }
        String cleaned = Jsoup.clean(html, SAFELIST);
        if (!cleaned.equals(html)) {
            log.warn("富文本被 sanitize，traceId={}，user={}，原始长度={}，清洗后长度={}",
                    MDC.get("traceId"), currentUsername(), html.length(), cleaned.length());
        }
        return cleaned;
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser user) {
            return user.getUsername();
        }
        return "ANONYMOUS";
    }
}
