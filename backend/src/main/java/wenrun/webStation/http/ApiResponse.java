package wenrun.webStation.http;

import java.util.List;

/** 业务 JSON 的统一结构；成功数据与失败提示使用同一个响应契约。 */
public record ApiResponse<T>(String code, String message, T data, String requestId, List<FieldError> fieldErrors) {
    public static <T> ApiResponse<T> success(T data, String requestId) {
        return new ApiResponse<>("OK", "操作成功。", data, requestId, List.of());
    }

    static ApiResponse<Void> failure(String code, String message, String requestId, List<FieldError> fieldErrors) {
        return new ApiResponse<>(code, message, null, requestId, List.copyOf(fieldErrors));
    }

    public record FieldError(String field, String message) {}
}
