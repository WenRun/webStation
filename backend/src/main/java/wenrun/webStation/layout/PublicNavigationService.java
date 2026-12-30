package wenrun.webStation.layout;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import wenrun.webStation.card.CardAppearance;
import wenrun.webStation.card.CardPluginRegistry;

@Service
public class PublicNavigationService {
    private final PublicNavigationMapper navigation;
    private final CardPluginRegistry plugins;

    public PublicNavigationService(PublicNavigationMapper navigation, CardPluginRegistry plugins) {
        this.navigation = navigation;
        this.plugins = plugins;
    }

    public Projection read() {
        var items = new ArrayList<GridPosition>();
        var cards = new ArrayList<PublicCard>();
        for (var row : navigation.findPublishedCards()) {
            var plugin = plugins.find(row.type()).orElse(null);
            // 未注册类型或不支持的旧配置不公开；不要为兼容而回退到序列化原始 JSON。
            if (plugin == null || plugin.definition().configVersion() != row.configVersion()) continue;
            var definition = plugin.definition();
            if (row.w() < definition.minSize().w() || row.w() > GridRules.COLUMNS
                    || row.h() < definition.minSize().h() || row.h() > GridRules.MAX_ROWS) continue;
            String style = definition.styles().stream().anyMatch(value -> value.id().equals(row.style()))
                    ? row.style() : definition.defaultStyle();
            var published = new PublicCard(row.id(), definition.type(), row.title(), style,
                    plugin.publicFields(row.config()), CardAppearance.publicFields(row.appearance()));
            items.add(new GridPosition(published.id(), row.x(), row.y(), row.w(), row.h()));
            cards.add(published);
        }
        return new Projection(new LayoutService.Grid(GridRules.COLUMNS, List.copyOf(items)), List.copyOf(cards));
    }

    // 与本人 Card DTO 分离：即使私人 DTO 将来新增字段，也不会被误带入公开首页。
    public record PublicCard(String id, String type, String title, String style, JsonNode config,
                             @JsonInclude(JsonInclude.Include.NON_NULL) JsonNode appearance) {}
    public record Projection(LayoutService.Grid layout, List<PublicCard> cards) {}
}
