package wenrun.webStation.card;

import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import wenrun.webStation.http.RequestFailure;

/**
 * 搜索框组件：输入与跳转全部发生在浏览器端，服务端不保存搜索关键词，
 * 也不代理任何搜索流量。配置只存引擎选择，且不感知卡片样式（样式保存在
 * 卡片行的 style 列）：engine 从预置引擎白名单中选择，由前端编辑器提交，
 * 因此一张卡可以带 engine 键也可以为空（为空时前端按默认引擎处理）。
 * 引擎固定为平台预置四项，不接受自定义引擎或自定义搜索接口地址。
 */
@Component
final class SearchCardPlugin implements CardPlugin {
    // 与前端 cards/searchNavigate.ts 的引擎映射保持同一份语义（id 与跳转模板）；
    // 后端只校验 id，不在这里维护展示文案与跳转地址。
    private static final Set<String> ENGINE_IDS = Set.of("google", "bing", "baidu", "duck");
    static final String DEFAULT_ENGINE = "google";
    private static final CardDefinition DEFINITION = new CardDefinition("search", "1.0.0", 1,
            "搜索框", "简约搜索输入，预置四引擎与网址直达", "search",
            List.of(new CardDefinition.Style("light", "浅色")), "light",
            new CardDefinition.Size(12, 2), new CardDefinition.Size(8, 2));

    @Override
    public CardDefinition definition() {
        return DEFINITION;
    }

    @Override
    public JsonNode normalize(JsonNode config) {
        if (config == null || !config.isObject() ||
                config.size() != (config.has("engine") ? 1 : 0)) {
            throw invalidConfig();
        }
        var normalized = JsonNodeFactory.instance.objectNode();
        JsonNode engine = config.path("engine");
        if (!engine.isMissingNode()) {
            if (!engine.isString() || !ENGINE_IDS.contains(engine.stringValue())) {
                throw invalidConfig();
            }
            normalized.put("engine", engine.stringValue());
        }
        return normalized;
    }

    @Override
    public JsonNode publicFields(JsonNode config) {
        var safe = JsonNodeFactory.instance.objectNode();
        if (config == null || !config.isObject()) return safe;
        // 重新构造白名单而不是删减原配置：访客需要与主人一致的引擎选择；
        // 引擎损坏时省略该键，前端按默认引擎兜底，不抛异常也不透传其余内容。
        JsonNode engine = config.path("engine");
        if (engine.isString() && ENGINE_IDS.contains(engine.stringValue())) {
            safe.put("engine", engine.stringValue());
        }
        return safe;
    }

    private static RequestFailure invalidConfig() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_CONFIG",
                "搜索框设置不正确：引擎须从预置列表（Google、必应、百度、DuckDuckGo）中选择。");
    }
}
