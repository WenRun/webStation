package wenrun.webStation.card;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import wenrun.webStation.http.RequestFailure;

@Component
final class LinkCardPlugin implements CardPlugin {
    private static final int MAX_URL_LENGTH = 2048;
    private static final CardDefinition DEFINITION = new CardDefinition("link", "1.0.0", 1,
            "链接", "网站或服务入口", "link",
            List.of(new CardDefinition.Style("light", "浅色"), new CardDefinition.Style("soft", "淡彩"),
                    new CardDefinition.Style("dark", "深色")), "light",
            new CardDefinition.Size(6, 1), new CardDefinition.Size(4, 1));

    @Override
    public CardDefinition definition() {
        return DEFINITION;
    }

    @Override
    public JsonNode normalize(JsonNode config) {
        if (config == null || !config.isObject() || config.size() !=
                ((config.has("lanUrl") ? 1 : 0) + (config.has("wanUrl") ? 1 : 0))) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_CONFIG", "链接卡只接受内网地址和外网地址。");
        }
        String lan = normalizeUrl(config.path("lanUrl"));
        String wan = normalizeUrl(config.path("wanUrl"));
        if (lan == null && wan == null) throw invalidUrl();
        var normalized = JsonNodeFactory.instance.objectNode();
        if (lan != null) normalized.put("lanUrl", lan);
        if (wan != null) normalized.put("wanUrl", wan);
        return normalized;
    }

    @Override
    public void validateGuest(JsonNode config) {
        if (config.has("lanUrl") || !config.has("wanUrl")) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_URL", "访客链接只允许填写外网地址。");
        }
    }

    @Override
    public JsonNode publicFields(JsonNode config) {
        var safe = JsonNodeFactory.instance.objectNode();
        if (config != null && config.isObject()) {
            try {
                // 只取明确可公开的 WAN 地址。缺失、损坏或含凭据时仍可展示标题，但不可跳转。
                String url = normalizeUrl(config.path("wanUrl"));
                if (url != null) safe.put("wanUrl", url);
            } catch (RequestFailure invalid) {
                return safe;
            }
        }
        return safe;
    }

    private static String normalizeUrl(JsonNode input) {
        if (input.isMissingNode() || input.isNull()) return null;
        if (!input.isString()) throw invalidUrl();
        String value = input.stringValue().strip();
        if (value.isEmpty()) return null;
        if (value.codePointCount(0, value.length()) > MAX_URL_LENGTH || value.codePoints().anyMatch(
                c -> Character.isISOControl(c) || Character.isSpaceChar(c) || Character.isWhitespace(c)
                        || (c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE))) throw invalidUrl();
        try {
            // 只做离线语法校验，不解析 DNS 或访问目标。保留路径、查询和片段，不误用站点来源白名单。
            URI url = new URI(value);
            if (!("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()))
                    || url.getHost() == null || url.getRawUserInfo() != null || url.getRawAuthority().endsWith(":")
                    || url.getPort() > 65535) throw invalidUrl();
            return value;
        } catch (URISyntaxException invalid) {
            throw invalidUrl();
        }
    }

    private static RequestFailure invalidUrl() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_URL",
                "至少填写一个有效的 HTTP(S) 地址；地址不能包含账号或密码，单个地址不超过 2048 个字符。");
    }
}
