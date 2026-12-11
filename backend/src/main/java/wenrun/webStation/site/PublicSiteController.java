package wenrun.webStation.site;

import com.fasterxml.jackson.annotation.JsonInclude;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.http.RequestFailure;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PublicSiteController {
    private final PublicSiteService site;

    /** 绑定站点公开展示所需的配置服务。 */
    PublicSiteController(PublicSiteService site) {
        this.site = site;
    }

    /** 服务端按当前会话确定本人视图；公开视图不返回当前账号或接受指定工作区。 */
    @GetMapping("/api/home")
    HomeView home(@RequestParam MultiValueMap<String, String> query, @AuthenticationPrincipal SessionIdentity identity) {
        if (!query.isEmpty() && !(query.size() == 1 && List.of("public").equals(query.get("view")))) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_HOME_VIEW", "无效的首页参数。");
        }
        SessionIdentity.Viewer viewer = query.isEmpty() && identity != null ? identity.viewer() : null;
        return new HomeView(viewer == null ? "public" : "personal",
                new Appearance(siteName(), null, List.of(), new Background("builtin", List.of())),
                new Network("wan"), new Layout(24, List.of()), List.of(), viewer);
    }

    /** 为匿名页面读取站点名称和注册可用状态，不返回站点管理配置。 */
    @GetMapping("/api/site/public")
    PublicSite metadata() {
        return new PublicSite(siteName(), site.registrationOpen());
    }

    /** 尚未完成数据库初始化时明确返回 503，不用空名称掩盖异常。 */
    private String siteName() {
        String name = site.name();
        if (name == null) {
            throw new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "SITE_NOT_READY", "站点尚未完成数据库初始化。");
        }
        return name;
    }

    record HomeView(String view, Appearance appearance, Network network, Layout layout, List<Object> cards,
                    @JsonInclude(JsonInclude.Include.NON_NULL) SessionIdentity.Viewer viewer) {}
    record Appearance(String name, String logoUrl, List<Object> filings, Background background) {}
    record Background(String mode, List<Object> images) {}
    record Network(String mode) {}
    record Layout(int columns, List<Object> items) {}
    record PublicSite(String name, boolean registrationAvailable) {}
}
