package wenrun.webStation.card;

import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import wenrun.webStation.http.RequestFailure;

/**
 * 卡片外观定制的平台级白名单校验。定制样式不属于任何插件的业务配置：
 * 插件 normalize 只认自己的键，因此 appearance 由通用规则校验和重建，
 * 个人与访客工作区使用各自实例的样式，公开读取时重新校验。
 * 缺省键表示跟随平台样式；等于默认值的键（opacity 1、standard 档）在规范化时剔除，
 * 空对象与 NULL 等价于完全跟随平台。
 */
public final class CardAppearance {
    private static final Set<String> FONTS = Set.of("small", "standard", "large");
    private static final Set<String> PADDINGS = Set.of("compact", "standard", "wide");
    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9a-f]{6}", Pattern.CASE_INSENSITIVE);
    private static final double MIN_OPACITY = 0.3;
    private static final int MAX_BORDER_WIDTH = 6;
    private static final int MAX_BORDER_RADIUS = 28;

    private CardAppearance() {}

    /** 缺省输入返回 null（无定制）；其余输入必须为对象并按白名单重建，非法值整体拒绝。 */
    static JsonNode normalize(JsonNode appearance) {
        if (appearance == null || appearance.isMissingNode() || appearance.isNull()) return null;
        if (!appearance.isObject() ||
                appearance.size() != (appearance.has("opacity") ? 1 : 0) + (appearance.has("backgroundOpacity") ? 1 : 0) + (appearance.has("fontScale") ? 1 : 0)
                        + (appearance.has("contentScale") ? 1 : 0) + (appearance.has("paddingX") ? 1 : 0) + (appearance.has("paddingY") ? 1 : 0)
                        + (appearance.has("padding") ? 1 : 0) + (appearance.has("background") ? 1 : 0)
                        + (appearance.has("border") ? 1 : 0)) {
            throw invalid();
        }
        var normalized = JsonNodeFactory.instance.objectNode();
        JsonNode opacity = appearance.path("opacity");
        if (!opacity.isMissingNode()) {
            if (!opacity.isNumber() || opacity.doubleValue() < MIN_OPACITY || opacity.doubleValue() > 1) throw invalid();
            // 等于默认值的设置不落库，存储里只保留真正的覆盖。
            if (opacity.doubleValue() != 1) normalized.put("opacity", Math.round(opacity.doubleValue() * 100) / 100.0);
        }
        JsonNode backgroundOpacity = appearance.path("backgroundOpacity");
        if (!backgroundOpacity.isMissingNode()) {
            // 背景独立于整卡透明度，允许完全透明，缺省值为不透明。
            if (!backgroundOpacity.isNumber() || backgroundOpacity.doubleValue() < 0 || backgroundOpacity.doubleValue() > 1) throw invalid();
            if (backgroundOpacity.doubleValue() != 1) normalized.put("backgroundOpacity", Math.round(backgroundOpacity.doubleValue() * 100) / 100.0);
        }
        JsonNode contentScale = appearance.path("contentScale");
        if (!contentScale.isMissingNode()) {
            if (!contentScale.isIntegralNumber() || !contentScale.canConvertToInt() || contentScale.intValue() < 50 || contentScale.intValue() > 150) throw invalid();
            if (contentScale.intValue() != 100) normalized.put("contentScale", contentScale.intValue());
        }
        // 两个方向可分别跟随组件默认值，0px 是有效覆盖。
        for (String key : Set.of("paddingX", "paddingY")) {
            JsonNode value = appearance.path(key);
            if (!value.isMissingNode()) {
                if (!canonInt(value, 64)) throw invalid();
                normalized.put(key, value.intValue());
            }
        }
        JsonNode fontScale = appearance.path("fontScale");
        if (!fontScale.isMissingNode()) {
            if (!fontScale.isString() || !FONTS.contains(fontScale.stringValue())) throw invalid();
            if (!"standard".equals(fontScale.stringValue())) normalized.put("fontScale", fontScale.stringValue());
        }
        JsonNode padding = appearance.path("padding");
        if (!padding.isMissingNode()) {
            if (!padding.isString() || !PADDINGS.contains(padding.stringValue())) throw invalid();
            if (!"standard".equals(padding.stringValue())) normalized.put("padding", padding.stringValue());
        }
        JsonNode background = appearance.path("background");
        if (!background.isMissingNode()) {
            if (!background.isString() || !HEX_COLOR.matcher(background.stringValue()).matches()) throw invalid();
            normalized.put("background", background.stringValue().toLowerCase());
        }
        JsonNode border = appearance.path("border");
        if (!border.isMissingNode()) {
            if (!border.isObject() || border.size() != (border.has("color") ? 1 : 0) + (border.has("width") ? 1 : 0)
                    + (border.has("radius") ? 1 : 0)) {
                throw invalid();
            }
            var normalizedBorder = JsonNodeFactory.instance.objectNode();
            JsonNode color = border.path("color");
            if (!color.isMissingNode()) {
                if (!color.isString() || !HEX_COLOR.matcher(color.stringValue()).matches()) throw invalid();
                normalizedBorder.put("color", color.stringValue().toLowerCase());
            }
            JsonNode width = border.path("width");
            if (!width.isMissingNode()) {
                if (!canonInt(width, MAX_BORDER_WIDTH)) throw invalid();
                normalizedBorder.put("width", width.intValue());
            }
            JsonNode radius = border.path("radius");
            if (!radius.isMissingNode()) {
                if (!canonInt(radius, MAX_BORDER_RADIUS)) throw invalid();
                normalizedBorder.put("radius", radius.intValue());
            }
            if (!normalizedBorder.isEmpty()) normalized.set("border", normalizedBorder);
        }
        return normalized;
    }

    /** 公开读取时只返回白名单重建的样式。历史脏数据回退到平台默认，避免泄露未知字段或中断首页。 */
    public static JsonNode publicFields(JsonNode appearance) {
        try {
            var style = normalize(appearance);
            return style == null || style.isEmpty() ? null : style;
        } catch (RequestFailure invalid) {
            return null;
        }
    }

    private static boolean canonInt(JsonNode value, int max) {
        return value.isIntegralNumber() && value.canConvertToInt() && value.intValue() >= 0 && value.intValue() <= max;
    }

    private static RequestFailure invalid() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_APPEARANCE",
                "外观设置不正确：卡片透明度须在 0.3–1、背景透明度在 0–1，内容缩放为 50–150%，内边距 0–64px，颜色为 #rrggbb，边框宽度 0–6px、圆角 0–28px。");
    }
}
