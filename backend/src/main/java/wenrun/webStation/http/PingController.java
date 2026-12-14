package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class PingController {
    /**
     * 首页测速用的空操作探针，访客也可访问：浏览器据此测量到站点的往返时间，显示在网络状态旁。
     * 不读数据库、会话或请求参数，没有任何副作用；响应沿用统一结构且不缓存，不能当作业务可用性的依据（就绪状态看 /readyz）。
     */
    @GetMapping("/api/ping")
    ApiResponse<Void> ping(HttpServletRequest request) {
        return ApiResponse.success(null, RequestMetadataFilter.requestId(request));
    }
}
