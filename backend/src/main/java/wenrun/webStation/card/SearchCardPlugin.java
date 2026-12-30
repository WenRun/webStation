package wenrun.webStation.card;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import wenrun.webStation.http.RequestFailure;

/** 只保存卡片的引擎设置。关键词和目标请求留在浏览器，服务端不访问引擎或图标地址。 */
@Component
final class SearchCardPlugin implements CardPlugin {
    private static final CardDefinition DEFINITION = new CardDefinition("search", "1.0.0", 1,
            "搜索框", "自定义搜索引擎、图标与网址直达", "search",
            List.of(new CardDefinition.Style("light", "浅色")), "light",
            new CardDefinition.Size(12, 2), new CardDefinition.Size(8, 1));
    private static final String TOKEN = "{query}";
    private static final Set<String> BUILTIN_ICONS = Set.of("auto", "google", "baidu");
    // 32×32 RGBA 固定为 4096 字节，禁止任意图片容器、外链及可执行内容。
    private static final Pattern PIXELS = Pattern.compile("rgba:[A-Za-z0-9+/]{5462}==");
    private static final Pattern URL_PREFIX = Pattern.compile("(?i)^https?://[^/?#]+[/?]");

    @Override
    public CardDefinition definition() {
        return DEFINITION;
    }

    @Override
    public JsonNode normalize(JsonNode config) {
        if (config == null || !config.isObject() || config.size() != 2) throw invalidConfig();
        var engines = config.path("engines");
        var index = config.path("defaultEngine");
        // 保持列表顺序，默认索引只能指向同一张卡内的有效项。限制数量以适配单卡请求上限。
        if (!engines.isArray() || engines.isEmpty() || engines.size() > 8
                || !index.isIntegralNumber() || !index.canConvertToInt()
                || index.intValue() < 0 || index.intValue() >= engines.size()) throw invalidConfig();
        var normalized = JsonNodeFactory.instance.objectNode();
        normalized.put("defaultEngine", index.intValue());
        var list = normalized.putArray("engines");
        for (var item : engines) {
            if (!item.isObject() || item.size() != 3) throw invalidConfig();
            String name = text(item.path("name")).strip();
            String url = text(item.path("url"));
            String icon = text(item.path("icon"));
            if (name.isBlank() || name.codePointCount(0, name.length()) > 32
                    || !validUrl(url) || !(BUILTIN_ICONS.contains(icon) || PIXELS.matcher(icon).matches())) {
                throw invalidConfig();
            }
            list.addObject().put("name", name).put("url", url).put("icon", icon);
        }
        return normalized;
    }

    private static String text(JsonNode value) {
        if (!value.isString() || value.stringValue().codePoints().anyMatch(c ->
                Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE)) throw invalidConfig();
        return value.stringValue();
    }

    private static boolean validUrl(String value) {
        int start = value.indexOf(TOKEN);
        // 替换前先限定占位符位置。只校验替换后的 URI 会误收主机名中含占位符的地址。
        if (start < 0 || start != value.lastIndexOf(TOKEN) || value.getBytes(StandardCharsets.UTF_8).length > 2048
                || !URL_PREFIX.matcher(value.substring(0, start)).find() || value.substring(0, start).contains("#")) return false;
        try {
            var url = new URI(value.replace(TOKEN, "x"));
            return url.getHost() != null && url.getRawUserInfo() == null
                    && !url.getRawAuthority().endsWith(":") && url.getPort() <= 65535;
        } catch (URISyntaxException malformed) {
            return false;
        }
    }

    @Override
    public JsonNode publicFields(JsonNode config) {
        // 公开卡片仅投影通过白名单重建的列表，损坏数据不向访客透传。
        try {
            return normalize(config);
        } catch (RequestFailure invalid) {
            return JsonNodeFactory.instance.objectNode();
        }
    }

    private static RequestFailure invalidConfig() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_CONFIG",
                "请配置 1–8 个有效引擎及默认项，搜索地址须在 HTTP(S) 路径或查询中包含一个 {query}。");
    }
}
