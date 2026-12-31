package wenrun.webStation.card;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import wenrun.webStation.http.RequestFailure;

/**
 * 时钟组件：时间与日期按访问设备时区在浏览器端计算，服务端不保存任何时刻。
 * 配置只存展示设置，且不感知卡片样式（样式保存在卡片行的 style 列）：
 * format 为 12/24 小时制，cities 为世界时钟样式的预置城市，两键按联合白名单校验，
 * 由前端编辑器按所选样式提交对应字段，因此一张卡可以只带其中一个键或为空。
 */
@Component
final class ClockCardPlugin implements CardPlugin {
    static final int MAX_CITIES = 3;
    // 与前端 cards/clockTime.ts 的预置城市保持同一份语义（id、名称、IANA 时区）；
    // 后端只校验 id，不在这里维护展示文案。
    private static final Set<String> CITY_IDS = Set.of(
            "los-angeles", "new-york", "sao-paulo", "london", "paris", "moscow",
            "dubai", "tokyo", "seoul", "singapore", "sydney", "auckland");
    private static final CardDefinition DEFINITION = new CardDefinition("clock", "1.0.0", 1,
            "时钟", "本地时间和日期，十种时钟类型", "clock",
            List.of(new CardDefinition.Style("analog", "经典指针", "带日期窗的模拟表盘", 5, 4, 4, 2),
                    new CardDefinition.Style("digital", "轻盈数字", "时分、秒数与当天日期", 6, 2, 4, 1),
                    new CardDefinition.Style("world", "世界时钟", "对照一至三地的时间与昼夜", 9, 4, 6, 2),
                    new CardDefinition.Style("flip", "翻页数字", "按分钟翻动的数字时钟", 6, 3, 4, 2),
                    new CardDefinition.Style("calendar", "日历时钟", "时间与本周或整月日历", 7, 4, 4, 2),
                    new CardDefinition.Style("aurora", "极光时刻", "随时段变化的天空与时间", 8, 4, 4, 2),
                    new CardDefinition.Style("clear", "极简透明", "透明底的时分与日期", 5, 1, 4, 1),
                    new CardDefinition.Style("rings", "环形时光", "三层圆环显示时分秒", 5, 4, 4, 2),
                    new CardDefinition.Style("nixie", "复古辉光管", "琥珀色灯管显示时分", 6, 2, 4, 1),
                    new CardDefinition.Style("matrix", "像素点阵", "点阵显示时分秒与星期", 6, 2, 4, 1)),
            "digital",
            new CardDefinition.Size(6, 4), new CardDefinition.Size(4, 1));

    @Override
    public CardDefinition definition() {
        return DEFINITION;
    }

    @Override
    public JsonNode normalize(JsonNode config) {
        if (config == null || !config.isObject() ||
                config.size() != ((config.has("format") ? 1 : 0) + (config.has("cities") ? 1 : 0))) {
            throw invalidConfig();
        }
        var normalized = JsonNodeFactory.instance.objectNode();
        JsonNode format = config.path("format");
        if (!format.isMissingNode()) {
            if (!format.isString() || !("24".equals(format.stringValue()) || "12".equals(format.stringValue()))) {
                throw invalidConfig();
            }
            normalized.put("format", format.stringValue());
        }
        JsonNode cities = config.path("cities");
        if (!cities.isMissingNode()) {
            if (!cities.isArray()) throw invalidConfig();
            // 去重并保留第一次出现的位置；未知城市或去重后不在 1–3 个之间时整体拒绝，不静默截断。
            var seen = new LinkedHashSet<String>();
            for (JsonNode entry : cities) {
                if (!entry.isString() || !CITY_IDS.contains(entry.stringValue())) throw invalidConfig();
                seen.add(entry.stringValue());
            }
            if (seen.isEmpty() || seen.size() > MAX_CITIES) throw invalidConfig();
            var list = normalized.putArray("cities");
            for (String id : seen) list.add(id);
        }
        return normalized;
    }

    @Override
    public JsonNode publicFields(JsonNode config) {
        var safe = JsonNodeFactory.instance.objectNode();
        if (config == null || !config.isObject()) return safe;
        // 重新构造白名单而不是删减原配置：访客只得到时间制式与世界城市，两者都是展示内容；
        // 单个键损坏时仅丢弃该键，不连带隐藏另一个可展示的设置。
        JsonNode format = config.path("format");
        if (format.isString() && ("24".equals(format.stringValue()) || "12".equals(format.stringValue()))) {
            safe.put("format", format.stringValue());
        }
        JsonNode cities = config.path("cities");
        if (cities.isArray()) {
            var seen = new LinkedHashSet<String>();
            for (JsonNode entry : cities) {
                if (!entry.isString() || !CITY_IDS.contains(entry.stringValue())) continue;
                seen.add(entry.stringValue());
            }
            // 去重后不在 1–3 个之间说明数据已损坏，整体省略而不是静默截断。
            if (!seen.isEmpty() && seen.size() <= MAX_CITIES) {
                var list = safe.putArray("cities");
                for (String id : seen) list.add(id);
            }
        }
        return safe;
    }

    private static RequestFailure invalidConfig() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_CONFIG",
                "时钟设置不正确：小时制只能选 24 或 12，世界城市须从预置列表选择 1–" + MAX_CITIES + " 个。");
    }
}
