package com.iopsdesk.common;

import lombok.Getter;

/**
 * 枚举只定义 code 与默认文案。运行时文案由 ERROR_CODE 表 + ErrorCodeRegistry 热加载覆盖。
 * 注意：文案可热改，抛出逻辑必须发版。
 */
@Getter
public enum ErrorCode {
    SUCCESS(0, "success"),
    BAD_REQUEST(1001, "参数错误，请检查输入"),
    UNAUTHORIZED(1002, "未登录或登录已过期，请重新登录"),
    RECORD_NOT_FOUND(2001, "记录不存在或已被删除"),
    LOGIN_FAILED(2002, "用户名或密码错误，或账户不可用"),
    NO_PERMISSION(2003, "无权限访问该功能，请联系管理员"),
    ORDER_VERSION_CONFLICT(1006, "数据已被他人修改，请刷新后重试"),
    TOO_MANY_REQUESTS(429, "登录尝试过于频繁，请稍后再试"),
    INTERNAL_ERROR(500, "系统繁忙，请稍后重试");

    private final int code;
    private final String defaultMessage;

    ErrorCode(int code, String defaultMessage) {
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public static ErrorCode of(int code) {
        for (ErrorCode value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return INTERNAL_ERROR;
    }
}