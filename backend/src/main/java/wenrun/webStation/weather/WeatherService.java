package wenrun.webStation.weather;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 仅访问固定供应方，坐标由卡片配置提供，任何请求都不能指定网络地址。 */
@Service
public class WeatherService {
    private final JsonMapper json;
    private final boolean enabled;
    private final QWeatherSettings settings;
    private final QWeatherClient qweather;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final LinkedHashMap<String, Entry> cache = new LinkedHashMap<>(32, .75f, true);
    private record Entry(Instant expires, CompletableFuture<Weather> result) {}

    public WeatherService(JsonMapper json, @Value("${webstation.weather.enabled:false}") boolean enabled, QWeatherSettings settings, QWeatherClient qweather) {
        this.json = json;
        this.enabled = enabled;
        this.settings = settings;
        this.qweather = qweather;
    }

    public record Location(String city, Double latitude, Double longitude, boolean lookupOnly) {}
    public record Hour(String time, double temperature, int code, int precipitation) {}
    public record Day(String date, int code, double min, double max, String sunrise, String sunset, int daylight) {}
    public record Air(double aqi, Double pm25, String standard, String category) {}
    public record Alert(String title, String description) {}
    public record Weather(double temperature, double feels, int humidity, double wind, int code, boolean day,
                          List<Hour> hours, List<Day> days, Air air, List<Alert> alerts, String source, List<String> attributions) {}

    /** 城市搜索统一使用和风 GeoAPI，服务关闭时不混用其他供应方的城市结果。 */
    public List<Location> locations(String query) {
        var config = settings.current();
        return config.enabled() ? qweather.locations(config, query) : List.of();
    }

    /** 浏览器授权后用粗略坐标查询城市，不保存设备坐标。 */
    public List<Location> locate(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) return List.of();
        var config = settings.current();
        return config.enabled() ? qweather.locate(config, latitude, longitude) : List.of();
    }

    /** 根据站点配置选择供应方。和风启用时，失败不会自动切换供应方产生混用。 */
    public Weather forCard(JsonNode card, String style) {
        var config = settings.current();
        if (config.enabled()) return qweather.weatherCached(config, card, style);
        if (!card.path("latitude").isNumber() || !card.path("longitude").isNumber()) return null;
        return weather(card.path("latitude").doubleValue(), card.path("longitude").doubleValue(), "alert".equals(style));
    }

    /** 同地点并发共享一次请求，成功结果缓存 15 分钟，失败短暂缓存以减少重试压力。 */
    public Weather weather(double lat, double lon, boolean includeAlerts) {
        if (!enabled || !Double.isFinite(lat) || !Double.isFinite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) return null;
        String key = lat + "," + lon + ":" + includeAlerts;
        Entry entry;
        boolean owner = false;
        synchronized (cache) {
            entry = cache.get(key);
            if (entry == null || entry.expires().isBefore(Instant.now())) {
                entry = new Entry(Instant.now().plusSeconds(900), new CompletableFuture<>());
                cache.put(key, entry);
                if (cache.size() > 256) cache.remove(cache.keySet().iterator().next());
                owner = true;
            }
        }
        if (owner) {
            Weather result = null;
            try { result = fetch(lat, lon, includeAlerts); } catch (Exception ignored) { /* 外部服务失败仅影响该地点。 */ }
            entry.result().complete(result);
            if (result == null) {
                synchronized (cache) {
                    if (cache.get(key) == entry) cache.put(key, new Entry(Instant.now().plusSeconds(30), entry.result()));
                }
            }
        }
        return entry.result().join();
    }

    private Weather fetch(double lat, double lon, boolean includeAlerts) throws Exception {
        String coords = "latitude=" + lat + "&longitude=" + lon;
        var data = get("https://api.open-meteo.com/v1/forecast?" + coords
                + "&timezone=auto&forecast_days=7&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code,is_day"
                + "&wind_speed_unit=ms&hourly=temperature_2m,weather_code,precipitation_probability"
                + "&daily=weather_code,temperature_2m_min,temperature_2m_max,sunrise,sunset,daylight_duration");
        var current = data.path("current");
        if (!current.path("temperature_2m").isNumber()) return null;
        String time = current.path("time").stringValue();
        var hourly = data.path("hourly");
        var hours = new ArrayList<Hour>();
        var times = hourly.path("time");
        for (int i = 0; i < times.size() && hours.size() < 7; i++) {
            String t = times.path(i).stringValue();
            if (t != null && time != null && t.compareTo(time.substring(0, 13) + ":00") >= 0)
                hours.add(new Hour(t, number(hourly, "temperature_2m", i), (int) number(hourly, "weather_code", i),
                        (int) number(hourly, "precipitation_probability", i)));
        }
        var daily = data.path("daily");
        var days = new ArrayList<Day>();
        for (int i = 0; i < daily.path("time").size(); i++) {
            days.add(new Day(daily.path("time").path(i).stringValue(), (int) number(daily, "weather_code", i),
                    number(daily, "temperature_2m_min", i), number(daily, "temperature_2m_max", i),
                    daily.path("sunrise").path(i).stringValue(), daily.path("sunset").path(i).stringValue(),
                    (int) number(daily, "daylight_duration", i)));
        }
        Air air = null;
        try {
            var a = get("https://air-quality-api.open-meteo.com/v1/air-quality?" + coords + "&current=us_aqi,pm2_5").path("current");
            if (a.path("us_aqi").isNumber() && a.path("pm2_5").isNumber())
                air = new Air(a.path("us_aqi").doubleValue(), a.path("pm2_5").doubleValue(), "美国 AQI", null);
        } catch (Exception ignored) { /* 空气质量接口故障不影响天气预报。 */ }
        List<Alert> alerts = null;
        if (includeAlerts) {
            // NWS 仅覆盖其服务区域。先验证网格覆盖，再查询有效预警，失败与无预警分开表示。
            try {
                get("https://api.weather.gov/points/" + lat + "," + lon);
                var features = get("https://api.weather.gov/alerts/active?point=" + lat + "," + lon).path("features");
                if (features.isArray()) {
                    var list = new ArrayList<Alert>();
                    for (var feature : features) {
                        var props = feature.path("properties");
                        String title = props.path("headline").stringValue();
                        String description = props.path("description").stringValue();
                        if (title != null) list.add(new Alert(title, description == null ? "" : description));
                        if (list.size() >= 5) break;
                    }
                    alerts = List.copyOf(list);
                }
            } catch (Exception ignored) { /* 覆盖范围外或服务失败时不声称当地无预警。 */ }
        }
        return new Weather(current.path("temperature_2m").doubleValue(), current.path("apparent_temperature").doubleValue(),
                current.path("relative_humidity_2m").intValue(), current.path("wind_speed_10m").doubleValue(),
                current.path("weather_code").intValue(), current.path("is_day").intValue() == 1,
                List.copyOf(hours), List.copyOf(days), air, alerts, "open-meteo", List.of());
    }

    private static double number(JsonNode node, String key, int i) {
        var value = node.path(key).path(i);
        if (!value.isNumber()) throw new IllegalArgumentException("Incomplete weather data");
        return value.doubleValue();
    }

    private JsonNode get(String address) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(6))
                .header("Accept", "application/json").header("User-Agent", "webStation-weather/1.0").GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
            if (response.statusCode() != 200) throw new IllegalStateException("Weather provider unavailable");
            byte[] bytes = body.readNBytes(1024 * 1024 + 1);
            if (bytes.length > 1024 * 1024) throw new IllegalStateException("Weather response too large");
            return json.readTree(bytes);
        }
    }
}
