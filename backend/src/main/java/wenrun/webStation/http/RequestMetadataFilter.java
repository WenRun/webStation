package wenrun.webStation.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestMetadataFilter extends OncePerRequestFilter {
    public static final String REQUEST_ID = "webstation.requestId";
    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader(REQUEST_ID_HEADER, requestId(request));
        String path = request.getRequestURI().substring(request.getContextPath().length());
        // 个人会话与可撤回的导航数据都不能被客户端中间层缓存。
        if (isApi(request) || path.equals("/livez") || path.equals("/readyz")) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        }
        chain.doFilter(request, response);
    }

    static boolean isApi(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals("/api") || path.startsWith("/api/");
    }

    static String requestId(HttpServletRequest request) {
        // 只复用服务器写入的属性，不采信客户端传入的同名请求头。
        if (request.getAttribute(REQUEST_ID) instanceof String existing) return existing;
        String generated = UUID.randomUUID().toString();
        request.setAttribute(REQUEST_ID, generated);
        return generated;
    }
}
