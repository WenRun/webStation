package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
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

    /** 已登记的页面路径（含访客工作区）返回 SPA 壳。页面内容和个人资料由前端另行经 API 取得并在那里鉴权，这里对访客开放，不读会话。 */
    @GetMapping(value = {"/", "/help", "/privacy", "/login", "/register", "/workspace", "/workspace/account", "/workspace/cards", "/workspace/layout", "/workspace/appearance", "/workspace/backup", "/workspace/admin", "/workspace/admin/plugins", "/workspace/admin/guest"},
            produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<Resource> page() {
        return shell(HttpStatus.OK);
    }

    /**
     * 页面地址兜底。不在 /api、/assets、/error 之下且首段不带扩展名的 GET 地址都返回 SPA 壳，由前端路由显示「页面不存在」。
     * 壳本身不含账号数据，访客和登录用户都可读取。
     * 状态码保持 404：未知地址不被当成首页，监控和抓取工具也能识别。
     * 最后一段带扩展名的地址（例如缺失的脚本或 /robots.txt）按缺失文件处理，交给统一的 JSON 错误。
     */
    @GetMapping(value = {"/{first:^(?!api$|assets$|error$)[^.]*}", "/{first:^(?!api$|assets$|error$)[^.]*}/**"},
            produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<Resource> unknownPage(HttpServletRequest request) {
        String path = SessionAccessFilter.path(request);
        if (hasFileExtension(path)) throw new RequestFailure(HttpStatus.NOT_FOUND, "NOT_FOUND", "请求的资源不存在。");
        return shell(HttpStatus.NOT_FOUND);
    }

    /**
     * 安全规则据此放行页面地址兜底，条件与 {@link #unknownPage} 一致：只认 GET/HEAD，不在 /api、/assets、/error 之下，
     * 最后一段不带扩展名。这里不读取会话，也不改变任何状态。
     */
    static boolean isPageAddress(HttpServletRequest request) {
        String method = request.getMethod();
        if (!"GET".equals(method) && !"HEAD".equals(method)) return false;
        String path = SessionAccessFilter.path(request);
        String first = path.substring(1, path.indexOf('/', 1) < 0 ? path.length() : path.indexOf('/', 1));
        return !first.equals("api") && !first.equals("assets") && !first.equals("error") && !hasFileExtension(path);
    }

    private static boolean hasFileExtension(String path) {
        return path.substring(path.lastIndexOf('/') + 1).indexOf('.') >= 0;
    }

    private ResponseEntity<Resource> shell(HttpStatus status) {
        if (!index.exists()) {
            throw new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "FRONTEND_NOT_BUILT", "请先构建前端或启动 Vite 开发服务。");
        }
        // 壳随发布变化，不能长缓存；指纹文件由静态资源处理器单独设置。
        return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML).cacheControl(CacheControl.noCache()).body(index);
    }
}
