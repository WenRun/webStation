package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(RequestFailure.class)
    public ResponseEntity<ApiProblem> handleFailure(RequestFailure failure, HttpServletRequest request) {
        var response = ResponseEntity.status(failure.status()).contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore());
        if (failure.retryAfterSeconds() != null) {
            response.header(HttpHeaders.RETRY_AFTER, failure.retryAfterSeconds().toString());
        }
        return response.body(ApiProblem.of(request, failure.code(), failure.getMessage()));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiProblem> handleDatabase(DataAccessException error, HttpServletRequest request) {
        // 可按请求编号排查，但不能把 SQL、连接串或数据库异常原文送到前端。
        log.warn("Request {} could not access MySQL ({})", request.getAttribute(RequestMetadataFilter.REQUEST_ID),
                error.getClass().getSimpleName());
        return response(request, HttpStatus.SERVICE_UNAVAILABLE, "DATABASE_UNAVAILABLE", "站点数据库暂不可用，请稍后重试。");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiProblem> handleUnexpected(Exception error, HttpServletRequest request) {
        if (error instanceof ErrorResponse clientError && clientError.getStatusCode().is4xxClientError()) {
            var status = clientError.getStatusCode();
            return status.value() == 404
                    ? response(request, status, "NOT_FOUND", "请求的资源不存在。")
                    : response(request, status, "REQUEST_REJECTED", "请求无法处理。");
        }
        log.error("Request {} failed ({})", request.getAttribute(RequestMetadataFilter.REQUEST_ID),
                error.getClass().getSimpleName());
        return response(request, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "服务暂时无法处理此请求。");
    }

    private static ResponseEntity<ApiProblem> response(HttpServletRequest request, HttpStatusCode status,
                                                       String code, String message) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore()).body(ApiProblem.of(request, code, message));
    }
}
