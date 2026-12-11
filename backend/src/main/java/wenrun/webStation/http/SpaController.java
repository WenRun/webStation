package wenrun.webStation.http;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SpaController {
    private final Resource index = new ClassPathResource("static/index.html");

    // 仅页面路由回退到 SPA 壳；不存在的 API 和静态文件仍返回真实状态码。
    @GetMapping(value = {"/", "/help", "/privacy", "/login", "/register", "/workspace", "/workspace/account", "/workspace/admin"},
            produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<Resource> page() {
        if (!index.exists()) {
            throw new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "FRONTEND_NOT_BUILT", "请先构建前端或启动 Vite 开发服务。");
        }
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).cacheControl(CacheControl.noCache()).body(index);
    }
}
