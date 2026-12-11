package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 返回明确的业务错误，保留原 HTTP 状态和限流重试时间。 */
    @ExceptionHandler(RequestFailure.class)
    public ResponseEntity<ApiResponse<Void>> handleFailure(RequestFailure failure, HttpServletRequest request) {
        var headers = new HttpHeaders();
        if (failure.retryAfterSeconds() != null) {
            headers.set(HttpHeaders.RETRY_AFTER, failure.retryAfterSeconds().toString());
        }
        return ApiErrors.response(failure.status(), ApiErrors.error(request, failure.code(), failure.getMessage()), headers);
    }

    /** 数据库访问或事务连接失败返回 503，只用追踪号和异常类型定位问题。 */
    @ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class})
    public ResponseEntity<ApiResponse<Void>> handleDatabase(RuntimeException error, HttpServletRequest request) {
        // 可按请求编号排查，但不能把 SQL、连接串或数据库异常原文送到前端。
        var body = ApiErrors.error(request, "DATABASE_UNAVAILABLE", "站点数据库暂不可用，请稍后重试。");
        log.warn("请求 {} 无法访问 MySQL（{}）", body.requestId(), error.getClass().getSimpleName());
        return ApiErrors.response(HttpStatus.SERVICE_UNAVAILABLE, body, HttpHeaders.EMPTY);
    }

    /** 参数校验只返回字段和固定提示，不能回显被拒绝的值。 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException error, HttpServletRequest request) {
        var fields = error.getBindingResult().getFieldErrors().stream()
                .map(field -> new ApiResponse.FieldError(field.getField(), "字段值不正确。"))
                .distinct().toList();
        var body = ApiResponse.failure("INVALID_REQUEST", "请求参数校验失败。", RequestMetadataFilter.requestId(request), fields);
        return ApiErrors.response(HttpStatus.BAD_REQUEST, body, HttpHeaders.EMPTY);
    }

    /** 将 JSON 读取和参数类型错误归为 400，不向调用方暴露转换细节。 */
    @ExceptionHandler({HttpMessageNotReadableException.class, TypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> handleMalformed(HttpServletRequest request) {
        return ApiErrors.response(HttpStatus.BAD_REQUEST, ApiErrors.forStatus(request, HttpStatus.BAD_REQUEST), HttpHeaders.EMPTY);
    }

    /** 保留框架产生的 HTTP 错误状态及必要响应头，其他异常统一返回安全的 500。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception error, HttpServletRequest request) {
        if (error instanceof ErrorResponse framework && framework.getStatusCode().isError()) {
            var status = framework.getStatusCode();
            var body = ApiErrors.forStatus(request, status);
            if (status.is5xxServerError()) log.error("请求 {} 失败（{}）", body.requestId(), error.getClass().getSimpleName());
            return ApiErrors.response(status, body, protocolHeaders(framework.getHeaders()));
        }
        var body = ApiErrors.forStatus(request, HttpStatus.INTERNAL_SERVER_ERROR);
        log.error("请求 {} 失败（{}）", body.requestId(), error.getClass().getSimpleName());
        return ApiErrors.response(HttpStatus.INTERNAL_SERVER_ERROR, body, HttpHeaders.EMPTY);
    }

    private static HttpHeaders protocolHeaders(HttpHeaders source) {
        // 允许方法、媒体类型与重试依据必须随错误保留，原响应体相关的头则不可沿用。
        var headers = new HttpHeaders();
        for (String name : List.of(HttpHeaders.ALLOW, HttpHeaders.ACCEPT, HttpHeaders.ACCEPT_PATCH, HttpHeaders.RETRY_AFTER)) {
            List<String> values = source.get(name);
            if (values != null) headers.put(name, List.copyOf(values));
        }
        return headers;
    }
}
