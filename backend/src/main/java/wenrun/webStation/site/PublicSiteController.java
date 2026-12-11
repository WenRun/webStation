package wenrun.webStation.site;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.card.CardService;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.layout.LayoutService;
import wenrun.webStation.layout.PublicNavigationService;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class PublicSiteController {
    private final PublicSiteService site;
    private final LayoutService layouts;
    private final PublicNavigationService publicNavigation;
    private final PublicationAccess publication;

    /** 绑定相互隔离的本人布局和访客投影服务；访客路径不会使用当前会话工作区。 */
    PublicSiteController(PublicSiteService site, LayoutService layouts, PublicNavigationService publicNavigation,
                         PublicationAccess publication) {
        this.site = site;
        this.layouts = layouts;
        this.publicNavigation = publicNavigation;
        this.publication = publication;
    }

    /** 本人返回已保存布局；匿名或 ?view=public 只返回指定来源当前已放置、已公开的投影。 */
    @GetMapping("/api/home")
    HomeView home(@RequestParam MultiValueMap<String, String> query, @AuthenticationPrincipal SessionIdentity identity) {
        if (!query.isEmpty() && !(query.size() == 1 && List.of("public").equals(query.get("view")))) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_HOME_VIEW", "无效的首页参数。");
        }
        var appearance = new Appearance(site.requireName(), null, List.of(), new Background("builtin", List.of()));
        if (!query.isEmpty() || identity == null) {
            var publicView = publicNavigation.read();
            return new GuestHome("public", appearance, new PublicNetwork("wan"), publicView.layout(), publicView.cards());
        }
        var personal = layouts.readNavigation(identity);
        return new PersonalHome("personal", appearance, new PersonalNetwork("auto", site.lanOrigins()),
                personal.layout(), personal.cards(), identity.viewer(), publication.canPublish(identity));
    }

    /** 为匿名页面读取站点名称和注册可用状态，不返回站点管理配置。 */
    @GetMapping("/api/site/public")
    PublicSite metadata() {
        return new PublicSite(site.requireName(), site.registrationOpen());
    }

    sealed interface HomeView permits GuestHome, PersonalHome {}
    record GuestHome(String view, Appearance appearance, PublicNetwork network, LayoutService.Grid layout,
                     List<PublicNavigationService.PublicCard> cards) implements HomeView {}
    record PersonalHome(String view, Appearance appearance, PersonalNetwork network, LayoutService.Grid layout,
                        List<CardService.Card> cards, SessionIdentity.Viewer viewer, boolean canPublish) implements HomeView {}
    record Appearance(String name, String logoUrl, List<Object> filings, Background background) {}
    record Background(String mode, List<Object> images) {}
    record PublicNetwork(String mode) {}
    record PersonalNetwork(String mode, List<String> lanOrigins) {}
    record PublicSite(String name, boolean registrationAvailable) {}
}
