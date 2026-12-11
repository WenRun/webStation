package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

public record ApiProblem(String code, String message, String requestId, List<Object> fieldErrors) {
    public static ApiProblem of(HttpServletRequest request, String code, String message) {
        return new ApiProblem(code, message, (String) request.getAttribute(RequestMetadataFilter.REQUEST_ID), List.of());
    }
}
