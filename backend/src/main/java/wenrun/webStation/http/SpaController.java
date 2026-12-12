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

    /** 布局配置和数据管理等已知页面路径只返回 SPA 壳；个人资料权限由 API 校验，未知路径不回退。 */
    @GetMapping(value = {"/", "/help", "/privacy", "/login", "/register", "/workspace", "/workspace/account", "/workspace/cards", "/workspace/layout", "/workspace/appearance", "/workspace/backup", "/workspace/admin", "/workspace/admin/plugins"},
            produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<Resource> page() {
        if (!index.exists()) {
            throw new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "FRONTEND_NOT_BUILT", "请先构建前端或启动 Vite 开发服务。");
        }
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).cacheControl(CacheControl.noCache()).body(index);
    }
}
