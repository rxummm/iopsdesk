package com.iopsdesk.module.auth.dto;

/**
 * 登录/刷新响应。令牌只写 HttpOnly Cookie，绝不进入响应体，
 * 避免 XSS 直接读走 refreshToken。
 */
public record LoginResultVO(long expiresIn) {
}
