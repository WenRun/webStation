package wenrun.webStation.card;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import wenrun.webStation.http.RequestFailure;

/** 天气卡保存明确选中的地点和温度单位，运行时由服务端按地点取数。 */
@Component
final class WeatherCardPlugin implements CardPlugin {
    private static final CardDefinition DEFINITION = new CardDefinition("weather", "1.0.0", 1,
            "天气", "城市天气、预报及空气质量", "weather",
            List.of(new CardDefinition.Style("current", "实时天气", "当前温度与近期天气趋势", 6, 4, 4, 2),
                    new CardDefinition.Style("wide", "横向天气", "横向排列的天气概览", 10, 2, 6, 2),
                    new CardDefinition.Style("hourly", "逐小时预报", "未来数小时的天气与降水概率", 9, 3, 6, 2),
                    new CardDefinition.Style("weekly", "七日天气", "一周天气和每日温度范围", 12, 3, 7, 2),
                    new CardDefinition.Style("air", "空气质量", "空气质量指数与细颗粒物", 5, 3, 4, 2),
                    new CardDefinition.Style("sunset", "日出日落", "日出、日落与白昼时长", 6, 3, 4, 2),
                    new CardDefinition.Style("alert", "天气预警", "所选城市的官方预警", 6, 4, 4, 2),
                    new CardDefinition.Style("weeklist", "纵向天气预报", "逐日排列的一周天气", 6, 5, 4, 3)),
            "current", new CardDefinition.Size(6, 4), new CardDefinition.Size(4, 2));

    @Override
    public CardDefinition definition() { return DEFINITION; }

    @Override
    public JsonNode normalize(JsonNode config) {
        if (config == null || !config.isObject() || (config.size() != 2 && config.size() != 4)) throw invalid();
        var city = config.path("city");
        var unit = config.path("unit");
        var lat = config.path("latitude");
        var lon = config.path("longitude");
        if (!city.isString() || city.stringValue().isBlank() || city.stringValue().codePointCount(0, city.stringValue().length()) > 64
                || city.stringValue().codePoints().anyMatch(Character::isISOControl)
                || !unit.isString() || !List.of("C", "F").contains(unit.stringValue())) throw invalid();
        // 搜索服务不可用时允许只保存城市名称。未确认坐标的卡片保持无数据状态。
        if (config.size() == 2 && (config.has("latitude") || config.has("longitude"))) throw invalid();
        if (config.size() == 4 && (!lat.isNumber() || !lon.isNumber()
                || !Double.isFinite(lat.doubleValue()) || !Double.isFinite(lon.doubleValue())
                || Math.abs(lat.doubleValue()) > 90 || Math.abs(lon.doubleValue()) > 180)) throw invalid();
        var result = JsonNodeFactory.instance.objectNode();
        result.put("city", city.stringValue().strip());
        result.put("unit", unit.stringValue());
        if (config.size() == 4) {
            result.put("latitude", lat.doubleValue());
            result.put("longitude", lon.doubleValue());
        }
        return result;
    }

    @Override
    public JsonNode publicFields(JsonNode config) {
        // 坐标来自用户选中的城市，不读取设备定位。公开卡仅公开城市和单位，坐标留在服务端。
        var result = JsonNodeFactory.instance.objectNode();
        if (config != null && config.path("city").isString()) result.put("city", config.path("city").stringValue());
        if (config != null && config.path("unit").isString()) result.put("unit", config.path("unit").stringValue());
        return result;
    }

    private static RequestFailure invalid() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_CONFIG", "请选择有效城市和温度单位。");
    }
}
