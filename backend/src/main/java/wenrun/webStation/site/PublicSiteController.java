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

    PublicSiteController(PublicSiteService site) {
        this.site = site;
    }

    @GetMapping("/api/home")
    HomeView home(@RequestParam MultiValueMap<String, String> query, @AuthenticationPrincipal SessionIdentity identity) {
        // 访客可以明确选公开视图，但不能用 URL 参数选择工作区。
        if (!query.isEmpty() && !(query.size() == 1 && List.of("public").equals(query.get("view")))) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_HOME_VIEW", "无效的首页参数。");
        }
        SessionIdentity.Viewer viewer = query.isEmpty() && identity != null ? identity.viewer() : null;
        return new HomeView(viewer == null ? "public" : "personal",
                new Appearance(siteName(), null, List.of(), new Background("builtin", List.of())),
                new Network("wan"), new Layout(24, List.of()), List.of(), viewer);
    }

    @GetMapping("/api/site/public")
    PublicSite metadata() {
        // PLAT-02 接入注册后再读取正式的站点注册开关。
        return new PublicSite(siteName(), false);
    }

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
