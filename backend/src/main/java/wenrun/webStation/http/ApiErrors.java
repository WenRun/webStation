package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

/** MVC、Servlet 转发和安全过滤器共用的错误响应，不从异常对象取得显示文案。 */
final class ApiErrors {
    private ApiErrors() {}

    static ApiResponse<Void> forStatus(HttpServletRequest request, HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> error(request, "INVALID_REQUEST", "请求内容格式不正确。");
            case 401 -> error(request, "UNAUTHENTICATED", "需要登录。");
            case 403 -> error(request, "FORBIDDEN", "不允许执行此操作。");
            case 404 -> error(request, "NOT_FOUND", "请求的资源不存在。");
            case 405 -> error(request, "METHOD_NOT_ALLOWED", "请求方法不受支持。");
            case 406 -> error(request, "NOT_ACCEPTABLE", "请求的响应格式不受支持。");
            case 409 -> error(request, "CONFLICT", "请求与当前资源状态冲突。");
            case 413 -> error(request, "REQUEST_TOO_LARGE", "请求内容过大。");
            case 415 -> error(request, "UNSUPPORTED_MEDIA_TYPE", "请求内容类型不受支持。");
            case 429 -> error(request, "RATE_LIMITED", "尝试次数过多，请稍后再试。");
            case 503 -> error(request, "SERVICE_UNAVAILABLE", "服务暂不可用，请稍后重试。");
            default -> status.is4xxClientError() ? error(request, "REQUEST_REJECTED", "请求无法处理。")
                    : error(request, "INTERNAL_ERROR", "服务暂时无法处理此请求。");
        };
    }

    static ApiResponse<Void> error(HttpServletRequest request, String code, String message) {
        return ApiResponse.failure(code, message, RequestMetadataFilter.requestId(request), List.of());
    }

    static ResponseEntity<ApiResponse<Void>> response(HttpStatusCode status, ApiResponse<Void> body, HttpHeaders headers) {
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_JSON)
                .header(RequestMetadataFilter.REQUEST_ID_HEADER, body.requestId())
                .cacheControl(CacheControl.noStore()).body(body);
    }

    static void write(JsonMapper json, HttpServletRequest request, HttpServletResponse response, HttpStatusCode status)
            throws IOException {
        write(json, response, status, forStatus(request, status));
    }

    static void write(JsonMapper json, HttpServletResponse response, HttpStatusCode status, ApiResponse<Void> body)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(RequestMetadataFilter.REQUEST_ID_HEADER, body.requestId());
        json.writeValue(response.getOutputStream(), body);
    }
}
