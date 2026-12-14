package wenrun.webStation.site;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.appearance.AppearanceModels;
import wenrun.webStation.appearance.AppearanceService;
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
    private final AppearanceService appearance;
    private final ClientNetwork clientNetwork;

    /** 绑定相互隔离的本人布局和访客投影服务；访客路径不会使用当前会话工作区。 */
    PublicSiteController(PublicSiteService site, LayoutService layouts, PublicNavigationService publicNavigation,
                         PublicationAccess publication, AppearanceService appearance, ClientNetwork clientNetwork) {
        this.site = site;
        this.layouts = layouts;
        this.publicNavigation = publicNavigation;
        this.publication = publication;
        this.appearance = appearance;
        this.clientNetwork = clientNetwork;
    }

    /** 本人返回有效外观及已保存布局；匿名或 ?view=public 不读取私有覆盖，只返回默认外观和公开投影，也不带访客网络判断。 */
    @GetMapping("/api/home")
    HomeView home(@RequestParam MultiValueMap<String, String> query, @AuthenticationPrincipal SessionIdentity identity,
                  HttpServletRequest request) {
        if (!query.isEmpty() && !(query.size() == 1 && List.of("public").equals(query.get("view")))) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_HOME_VIEW", "无效的首页参数。");
        }
        if (!query.isEmpty() || identity == null) {
            var publicView = publicNavigation.read();
            return new GuestHome("public", appearance.effective(null), new PublicNetwork("wan"), publicView.layout(), publicView.cards());
        }
        var personal = layouts.readNavigation(identity);
        return new PersonalHome("personal", appearance.effective(identity), new PersonalNetwork("auto", clientNetwork.resolve(request)),
                personal.layout(), personal.cards(), identity.viewer(), publication.canPublish(identity));
    }

    /** 为登录、注册和公共说明页读取默认标识及注册可用状态，不返回个人覆盖。 */
    @GetMapping("/api/site/public")
    PublicSite metadata() {
        var brand = appearance.publicBrand();
        return new PublicSite(brand.name(), site.registrationOpen(), brand.logoUrl());
    }

    sealed interface HomeView permits GuestHome, PersonalHome {}
    record GuestHome(String view, AppearanceModels.View appearance, PublicNetwork network, LayoutService.Grid layout,
                     List<PublicNavigationService.PublicCard> cards) implements HomeView {}
    record PersonalHome(String view, AppearanceModels.View appearance, PersonalNetwork network, LayoutService.Grid layout,
                        List<CardService.Card> cards, SessionIdentity.Viewer viewer, boolean canPublish) implements HomeView {}
    record PublicNetwork(String mode) {}
    /** mode 是默认选项，不是服务端猜测的网络；clientNetwork 是服务端看到的访客网络（lan、wan 或 unknown），只用于本人选地址。 */
    record PersonalNetwork(String mode, String clientNetwork) {}
    record PublicSite(String name, boolean registrationAvailable, String logoUrl) {}
}
