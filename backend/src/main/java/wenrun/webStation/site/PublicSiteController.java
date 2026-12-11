package wenrun.webStation.site;

import com.fasterxml.jackson.annotation.JsonInclude;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.card.CardService;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.layout.LayoutService;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class PublicSiteController {
    private final PublicSiteService site;
    private final LayoutService layouts;

    /** 绑定公开站点配置与本人已保存导航服务；两种视图的卡片数据源分离。 */
    PublicSiteController(PublicSiteService site, LayoutService layouts) {
        this.site = site;
        this.layouts = layouts;
    }

    /** 本人首页只读取已提交的布局并给浏览器匹配入口所需的规则；匿名或显式公开视图不下发内网入口和私人卡片。 */
    @GetMapping("/api/home")
    HomeView home(@RequestParam MultiValueMap<String, String> query, @AuthenticationPrincipal SessionIdentity identity) {
        if (!query.isEmpty() && !(query.size() == 1 && List.of("public").equals(query.get("view")))) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_HOME_VIEW", "无效的首页参数。");
        }
        SessionIdentity.Viewer viewer = query.isEmpty() && identity != null ? identity.viewer() : null;
        var appearance = new Appearance(site.requireName(), null, List.of(), new Background("builtin", List.of()));
        // 发布尚未接入；不要用当前登录用户的布局填充任何公开响应。
        var navigation = viewer == null ? LayoutService.Navigation.empty() : layouts.readNavigation(identity);
        // 访客不读取入口清单；登录态按浏览器当前入口和本人偏好选择，不以请求头猜测网络。
        var network = viewer == null ? new Network("wan", null) : new Network("auto", site.lanOrigins());
        return new HomeView(viewer == null ? "public" : "personal", appearance, network,
                navigation.layout(), navigation.cards(), viewer);
    }

    /** 为匿名页面读取站点名称和注册可用状态，不返回站点管理配置。 */
    @GetMapping("/api/site/public")
    PublicSite metadata() {
        return new PublicSite(site.requireName(), site.registrationOpen());
    }

    record HomeView(String view, Appearance appearance, Network network, LayoutService.Grid layout, List<CardService.Card> cards,
                    @JsonInclude(JsonInclude.Include.NON_NULL) SessionIdentity.Viewer viewer) {}
    record Appearance(String name, String logoUrl, List<Object> filings, Background background) {}
    record Background(String mode, List<Object> images) {}
    record Network(String mode, @JsonInclude(JsonInclude.Include.NON_NULL) List<String> lanOrigins) {}
    record PublicSite(String name, boolean registrationAvailable) {}
}
