package wenrun.webStation.http;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class ServletErrorController implements ErrorController {
    private static final Logger log = LoggerFactory.getLogger(ServletErrorController.class);

    /** 处理容器错误转发；只使用容器状态，不返回默认错误页或异常详情。 */
    @RequestMapping("${spring.web.error.path:${error.path:/error}}")
    ResponseEntity<ApiResponse<Void>> error(HttpServletRequest request) {
        var raw = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatusCode status = raw instanceof Integer value && value >= 400 && value <= 599
                ? HttpStatusCode.valueOf(value) : HttpStatus.NOT_FOUND;
        var body = ApiErrors.forStatus(request, status);
        if (status.is5xxServerError()) log.warn("Servlet 请求 {} 失败，状态 {}", body.requestId(), status.value());
        return ApiErrors.response(status, body, HttpHeaders.EMPTY);
    }
}
