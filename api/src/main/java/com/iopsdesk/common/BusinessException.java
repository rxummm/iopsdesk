package com.iopsdesk.common;

import lombok.Getter;

/**
 * 业务异常：携带 code 与可选 data（例如 Excel 导入的错误行明细）。
 */
@Getter
public class BusinessException extends RuntimeException {
    private final int code;
    private Object data;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, errorCode.getDefaultMessage(), null);
    }

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode.getCode(), message, null);
    }

    public BusinessException(ErrorCode errorCode, String message, Object data) {
        this(errorCode.getCode(), message, data);
    }

    public BusinessException(int code, String message) {
        this(code, message, null);
    }

    public BusinessException(int code, String message, Object data) {
        super(message);
        this.code = code;
        this.data = data;
    }

    public BusinessException withData(Object data) {
        this.data = data;
        return this;
    }
}
