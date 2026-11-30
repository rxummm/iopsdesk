package com.iopsdesk.common;

import jakarta.validation.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * Spring 按最具体异常类型匹配，与 handler 书写顺序无关。
 */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    private final ErrorCodeRegistry errorCodeRegistry;

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Object>> handleBusiness(BusinessException ex) {
        log.warn("业务异常 code={} traceId={} msg={}", ex.getCode(), MDC.get("traceId"), ex.getMessage());
        return ResponseEntity.status(httpStatusOf(ex.getCode()))
                .body(ApiResponse.fail(ex.getCode(), resolveMessage(ex), ex.getData()));
    }

    /**
     * 错误码 → 协议级 HTTP 状态。
     * 原先业务异常一律回 200 + 信封里的 code，导致前端必须同时维护"HTTP 状态"和"信封 code"
     * 两套错误判断（P1-8）。现在状态码本身即表达成败，信封里的 code 只用于细分文案。
     */
    private HttpStatus httpStatusOf(int code) {
        return switch (ErrorCode.of(code)) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case NO_PERMISSION -> HttpStatus.FORBIDDEN;
            case RECORD_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ORDER_VERSION_CONFLICT -> HttpStatus.CONFLICT;
            case TOO_MANY_REQUESTS -> HttpStatus.TOO_MANY_REQUESTS;
            case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
            // BAD_REQUEST / LOGIN_FAILED 统一 400：登录失败若回 401 会触发前端自动续期，
            // 把"用户名或密码错误"误报成"登录已过期"。
            default -> HttpStatus.BAD_REQUEST;
        };
    }

    /**
     * 业务异常文案：优先用抛出时写明的具体原因（如“目录节点不可授权: ROOT_WORK”），
     * 只有没写具体原因（等价于默认文案）时才回落到 ERROR_CODE 表的可热改文案。
     * 早期实现一律只回默认文案，导致所有细分校验都退化成“参数错误，请检查输入”。
     */
    private String resolveMessage(BusinessException ex) {
        String custom = ex.getMessage();
        String fallback = errorCodeRegistry.message(ex.getCode());
        if (custom == null || custom.isBlank()) {
            return fallback;
        }
        return custom.equals(ErrorCode.of(ex.getCode()).getDefaultMessage()) ? fallback : custom;
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<ApiResponse<Object>> handleValid(Exception ex) {
        BindingResult bindingResult = ex instanceof MethodArgumentNotValidException invalid
                ? invalid.getBindingResult()
                : ((BindException) ex).getBindingResult();
        String detail = bindingResult.getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        String message = detail.isBlank() ? errorCodeRegistry.message(ErrorCode.BAD_REQUEST) : detail;
        return ResponseEntity.status(httpStatusOf(ErrorCode.BAD_REQUEST.getCode()))
                .body(ApiResponse.fail(ErrorCode.BAD_REQUEST.getCode(), message));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Object>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(httpStatusOf(ErrorCode.NO_PERMISSION.getCode()))
                .body(ApiResponse.fail(ErrorCode.NO_PERMISSION.getCode(),
                        errorCodeRegistry.message(ErrorCode.NO_PERMISSION)));
    }

    @ExceptionHandler(AuthenticationCredentialsNotFoundException.class)
    public ResponseEntity<ApiResponse<Object>> handleNoCredentials(AuthenticationCredentialsNotFoundException ex) {
        return ResponseEntity.status(httpStatusOf(ErrorCode.UNAUTHORIZED.getCode()))
                .body(ApiResponse.fail(ErrorCode.UNAUTHORIZED.getCode(),
                        errorCodeRegistry.message(ErrorCode.UNAUTHORIZED)));
    }

    @ExceptionHandler({ConstraintViolationException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ApiResponse<Object>> handleParam(Exception ex) {
        return ResponseEntity.status(httpStatusOf(ErrorCode.BAD_REQUEST.getCode()))
                .body(ApiResponse.fail(ErrorCode.BAD_REQUEST.getCode(), errorCodeRegistry.message(ErrorCode.BAD_REQUEST)));
    }

    /**
     * 路径 / 查询参数类型不匹配（如 GET /orders/abc）：属于客户端问题，
     * 必须回 400 参数错误，不能落入兜底 500"系统繁忙"（B-24）。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("参数类型不匹配 traceId={} name={} value={}", MDC.get("traceId"), ex.getName(), ex.getValue());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(ErrorCode.BAD_REQUEST.getCode(),
                        errorCodeRegistry.message(ErrorCode.BAD_REQUEST)));
    }

    /** 已下线的旧接口 / 不存在的路径返回 404 信封，而不是落入“系统繁忙”500。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Object>> handleNotFound(NoResourceFoundException ex) {
        // N-15：404 必须配 404 语义的业务码，否则前端按 code 分类时会误判为参数错误
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.fail(ErrorCode.RECORD_NOT_FOUND.getCode(), "接口不存在"));
    }

    /** 唯一键冲突：重复提交 / 重复授权等场景给出可操作的中文提示，而不是“系统繁忙”。 */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ApiResponse<Object>> handleDuplicateKey(DuplicateKeyException ex) {
        log.warn("唯一键冲突 traceId={} msg={}", MDC.get("traceId"), ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.fail(ErrorCode.BAD_REQUEST.getCode(),
                        "请勿重复提交，或该记录已存在"));
    }

    /**
     * 请求体不是合法 JSON / 类型不匹配：属于客户端问题，必须回 400 参数错误，
     * 而不是落入兜底 500“系统繁忙”让人误以为服务端故障。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Object>> handleUnreadable(HttpMessageNotReadableException ex) {
        log.warn("请求体解析失败 traceId={} msg={}", MDC.get("traceId"), ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(ErrorCode.BAD_REQUEST.getCode(),
                        errorCodeRegistry.message(ErrorCode.BAD_REQUEST)));
    }

    /**
     * 兜底：只返回通用文案 + traceId，堆栈只进日志，绝不外泄 SQL/路径/类名。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleOther(Exception ex) {
        String traceId = MDC.get("traceId");
        log.error("未处理异常 traceId={} : {}", traceId, ex.getMessage(), ex);
        String message = "系统繁忙，请稍后重试（追踪号：" + traceId + "）";
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.fail(ErrorCode.INTERNAL_ERROR.getCode(), message));
    }
}