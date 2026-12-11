package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

public record ApiProblem(String code, String message, String requestId, List<Object> fieldErrors) {
    public static ApiProblem of(HttpServletRequest request, String code, String message) {
        return new ApiProblem(code, message, (String) request.getAttribute(RequestMetadataFilter.REQUEST_ID), List.of());
    }

    static void write(JsonMapper json, HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                      String code, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        json.writeValue(response.getOutputStream(), of(request, code, message));
    }
}
