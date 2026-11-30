package com.iopsdesk.util;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

public final class CookieUtil {

    public static final String ACCESS = "access_token";
    public static final String REFRESH = "refresh_token";
    public static final String SERVER = "AS400_SERVER";
    private static final int ACCESS_MAX_AGE = 30 * 60;
    private static final int REFRESH_MAX_AGE = 7 * 24 * 60 * 60;

    private CookieUtil() {
    }

    public static void writeTokens(HttpServletResponse response, String access, String refresh, boolean secure) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(ACCESS, access, ACCESS_MAX_AGE, secure));
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(REFRESH, refresh, REFRESH_MAX_AGE, secure));
    }

    public static void clearTokens(HttpServletResponse response, boolean secure) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(ACCESS, "", 0, secure));
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(REFRESH, "", 0, secure));
    }

    private static String cookie(String name, String value, int maxAge, boolean secure) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/")
                .maxAge(maxAge)
                .build()
                .toString();
    }

    public static void writeServer(HttpServletResponse response, String server, boolean secure) {
        response.addHeader(HttpHeaders.SET_COOKIE,
                cookie(SERVER, server, 7 * 24 * 60 * 60, secure));
    }

    /** 登出时一并清掉，避免下一个用户复用上一个会话选中的 LPAR。 */
    public static void clearServer(HttpServletResponse response, boolean secure) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(SERVER, "", 0, secure));
    }

    public static String readServer(HttpServletRequest request) {
        return read(request, SERVER);
    }

    public static String read(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}