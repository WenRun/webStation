package wenrun.webStation.weather;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.zip.GZIPInputStream;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.weather.QWeatherSettings.Config;
import wenrun.webStation.weather.WeatherService.*;

/** 和风请求统一经过滑动窗口限流，天气数据按接口缓存，地理编码结果不缓存。 */
@Service
public class QWeatherClient {
    private final JsonMapper json;
    private final HttpClient http;
    private final ArrayDeque<Long> requests = new ArrayDeque<>();
    private long blockedUntil;
    private final LinkedHashMap<String, Cached> cache = new LinkedHashMap<>(64, .75f, true);
    private Config active;
    private final LinkedHashMap<String, Bundle> bundles = new LinkedHashMap<>(32, .75f, true);
    private record Bundle(Config config, long expires, CompletableFuture<Weather> value) {}
    private record Cached(long expires, CompletableFuture<JsonNode> value) {}

    @org.springframework.beans.factory.annotation.Autowired
    public QWeatherClient(JsonMapper json) {
        this(json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build());
    }

    QWeatherClient(JsonMapper json, HttpClient http) {
        this.json = json;
        this.http = http;
    }

    private synchronized boolean permit(int limit) {
        long now = System.nanoTime();
        if (now < blockedUntil) return false;
        while (!requests.isEmpty() && now - requests.peekFirst() >= Duration.ofMinutes(1).toNanos()) requests.removeFirst();
        if (requests.size() >= limit) return false;
        requests.addLast(now);
        return true;
    }

    private synchronized void pauseRequests(int seconds) {
        blockedUntil = Math.max(blockedUntil, System.nanoTime() + Duration.ofSeconds(seconds).toNanos());
    }

    private JsonNode request(Config config, String path) {
        if (!config.enabled() || !QWeatherSettings.validHost(config.host()) || !permit(config.perMinute())) return null;
        try {
            var req = HttpRequest.newBuilder(URI.create("https://" + config.host() + path))
                    .timeout(Duration.ofSeconds(8)).header("X-QW-Api-Key", config.key())
                    .header("Accept-Encoding", "gzip").GET().build();
            var response = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream raw = response.body()) {
                if (response.statusCode() != 200) {
                    // 上游限流或凭据错误时暂停请求，避免持续错误触发服务方风控。
                    if (response.statusCode() == 429 || response.statusCode() == 401 || response.statusCode() == 403) pauseRequests(60);
                    else if (response.statusCode() >= 500) pauseRequests(10);
                    return null;
                }
                InputStream body = response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")
                        ? new GZIPInputStream(raw) : raw;
                byte[] bytes = body.readNBytes(1024 * 1024 + 1);
                if (bytes.length > 1024 * 1024) return null;
                JsonNode data = json.readTree(bytes);
                return data.path("code").isString() && !"200".equals(data.path("code").stringValue()) ? null : data;
            }
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            return null;
        }
    }

    private JsonNode cached(Config config, String path, int seconds) {
        Cached item;
        boolean owner = false;
        synchronized (cache) {
            if (!config.equals(active)) { cache.clear(); active = config; }
            item = cache.get(path);
            if (item == null || item.expires() <= System.currentTimeMillis()) {
                item = new Cached(System.currentTimeMillis() + seconds * 1000L, new CompletableFuture<>());
                cache.put(path, item);
                if (cache.size() > 1024) cache.remove(cache.keySet().iterator().next());
                owner = true;
            }
        }
        if (owner) {
            JsonNode result = request(config, path);
            item.value().complete(result);
            if (result == null) synchronized (cache) {
                if (cache.get(path) == item) cache.put(path, new Cached(System.currentTimeMillis() + 30_000, item.value()));
            }
        }
        return item.value().join();
    }

    /** 只返回城市显示名。GeoAPI 数据不写入卡片或缓存，坐标在取天气时临时解析。 */
    public List<Location> locations(Config config, String query) {
        if (query == null || query.isBlank() || query.length() > 64) return List.of();
        return lookup(config, query.strip(), 10);
    }

    /** 反查最近城市，仅向和风发送保留两位小数的经纬度，不缓存地理查询结果。 */
    public List<Location> locate(Config config, double latitude, double longitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) return List.of();
        return lookup(config, String.format(java.util.Locale.ROOT, "%.2f,%.2f", longitude, latitude), 1);
    }

    private List<Location> lookup(Config config, String query, int count) {
        JsonNode data = request(config, "/geo/v2/city/lookup?number=" + count + "&lang=zh&location="
                + URLEncoder.encode(query, StandardCharsets.UTF_8));
        if (data == null) return List.of();
        var result = new ArrayList<Location>();
        for (var item : data.path("location")) {
            String city = cityName(item);
            if (!city.isBlank() && city.length() <= 64) result.add(new Location(city, null, null, true));
        }
        return result.stream().distinct().toList();
    }

    private static String cityName(JsonNode item) {
        var parts = new ArrayList<String>();
        for (String key : List.of("name", "adm2", "adm1", "country")) {
            var field = item.path(key);
            String v = field.isString() ? field.stringValue() : null;
            if (v != null && !v.isBlank() && !parts.contains(v)) parts.add(v);
        }
        return String.join(" · ", parts);
    }

    /** 缓存天气成品，合并同城市的临时地理解析；GeoAPI 原始结果不入缓存。 */
    public Weather weatherCached(Config config, JsonNode card, String style) {
        String key = card.path("city").stringValue() + ":" + card.path("latitude") + ":" + card.path("longitude") + ":" + style;
        Bundle bundle;
        boolean owner = false;
        synchronized (bundles) {
            bundle = bundles.get(key);
            if (bundle == null || !bundle.config().equals(config) || bundle.expires() <= System.currentTimeMillis()) {
                bundle = new Bundle(config, System.currentTimeMillis() + ("alert".equals(style) ? 300_000 : 900_000),
                        new CompletableFuture<>());
                bundles.put(key, bundle);
                if (bundles.size() > 256) bundles.remove(bundles.keySet().iterator().next());
                owner = true;
            }
        }
        if (owner) {
            Weather result = null;
            try { result = weather(config, card, style); } catch (RuntimeException ignored) { }
            bundle.value().complete(result);
            if (result == null) synchronized (bundles) {
                if (bundles.get(key) == bundle) bundles.put(key, new Bundle(config, System.currentTimeMillis() + 30_000, bundle.value()));
            }
        }
        return bundle.value().join();
    }

    public Weather weather(Config config, JsonNode card, String style) {
        double lat, lon;
        if (card.path("latitude").isNumber() && card.path("longitude").isNumber()) {
            lat = card.path("latitude").doubleValue(); lon = card.path("longitude").doubleValue();
        } else {
            String city = card.path("city").stringValue();
            if (city == null || city.isBlank()) return null;
            // GeoAPI 禁止存储其地理数据。只用用户保存的城市名查询，精确匹配行政区后临时使用坐标。
            JsonNode geo = request(config, "/geo/v2/city/lookup?number=20&lang=zh&location="
                    + URLEncoder.encode(city.split(" · ", -1)[0], StandardCharsets.UTF_8));
            if (geo == null) return null;
            lat = Double.NaN; lon = Double.NaN;
            for (var item : geo.path("location")) if (cityName(item).equals(city)
                    || (geo.path("location").size() == 1 && city.equals(item.path("name").stringValue()))) {
                try {
                    lat = Double.parseDouble(item.path("lat").stringValue());
                    lon = Double.parseDouble(item.path("lon").stringValue());
                } catch (RuntimeException ignored) { }
                break;
            }
        }
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) return null;
        String point = String.format(java.util.Locale.ROOT, "%.2f/%.2f", lat, lon);
        JsonNode now = cached(config, "/weather/v1/current/" + point + "?lang=zh&localTime=true", 900);
        if (now == null || !now.path("temperature").path("value").isNumber()) return null;
        var attrs = new ArrayList<String>();
        attribution(now, attrs);
        var days = new ArrayList<Day>();
        if (List.of("current", "wide", "weekly", "weeklist", "sunset").contains(style)) {
            JsonNode daily = cached(config, "/weather/v1/daily/" + point + "?days=7&lang=zh&localTime=true", 3600);
            if (daily != null) {
                attribution(daily, attrs);
                for (var d : daily.path("days")) {
                    String start = d.path("forecastStartTime").stringValue();
                    if (start == null || !d.path("temperatureMin").path("value").isNumber()
                            || !d.path("temperatureMax").path("value").isNumber()) continue;
                    String sunrise = d.path("astro").path("sunrise").stringValue();
                    String sunset = d.path("astro").path("sunset").stringValue();
                    int daylight = 0;
                    try { daylight = (int) Duration.between(OffsetDateTime.parse(sunrise), OffsetDateTime.parse(sunset)).toSeconds(); }
                    catch (RuntimeException ignored) { }
                    days.add(new Day(start.substring(0, 10), code(d.path("daytime").path("condition").path("code")),
                            value(d, "temperatureMin", "value"), value(d, "temperatureMax", "value"), sunrise, sunset, Math.max(0, daylight)));
                }
            }
        }
        var hours = new ArrayList<Hour>();
        if (List.of("current", "wide", "hourly").contains(style)) {
            JsonNode hourly = cached(config, "/weather/v1/hourly/" + point + "?hours=8&lang=zh&localTime=true", 1800);
            if (hourly != null) {
                attribution(hourly, attrs);
                for (var h : hourly.path("hours")) {
                    String time = h.path("forecastTime").stringValue();
                    if (time != null && h.path("temperature").path("value").isNumber())
                        hours.add(new Hour(time, value(h, "temperature", "value"), code(h.path("condition").path("code")),
                                (int) Math.round(h.path("precipitation").path("probability").doubleValue() * 100)));
                }
            }
        }
        Air air = null;
        if ("air".equals(style)) {
            JsonNode a = cached(config, "/airquality/v1/current/" + point + "?lang=zh", 1800);
            if (a != null) {
                attribution(a, attrs);
                JsonNode index = null;
                for (var i : a.path("indexes")) {
                    if (index == null) index = i;
                    if ("cn-mee".equals(i.path("code").stringValue())) { index = i; break; }
                }
                Double pm = null;
                for (var p : a.path("pollutants")) if ("pm2p5".equals(p.path("code").stringValue())
                        && p.path("concentration").path("value").isNumber()) pm = value(p, "concentration", "value");
                if (index != null && index.path("aqi").isNumber())
                    air = new Air(index.path("aqi").doubleValue(), pm, index.path("name").stringValue(), index.path("category").stringValue());
            }
        }
        List<Alert> alerts = null;
        if ("alert".equals(style)) {
            JsonNode a = cached(config, "/weatheralert/v1/current/" + point + "?lang=zh&localTime=true", 300);
            if (a != null && (a.path("alerts").isArray() || a.path("metadata").path("zeroResult").asBoolean())) {
                attribution(a, attrs);
                var list = new ArrayList<Alert>();
                for (var alert : a.path("alerts")) {
                    String title = alert.path("headline").stringValue();
                    if (title != null) list.add(new Alert(title, alert.path("description").stringValue()));
                }
                alerts = List.copyOf(list);
            }
        }
        // 和风实况没有昼夜标识，使用当地日出日落判断，缺失时使用晴天图标。
        boolean day = true;
        if (!days.isEmpty() && days.getFirst().sunrise() != null && days.getFirst().sunset() != null) {
            try {
                var time = OffsetDateTime.parse(now.path("validTime").stringValue()).toInstant();
                day = !time.isBefore(OffsetDateTime.parse(days.getFirst().sunrise()).toInstant())
                        && time.isBefore(OffsetDateTime.parse(days.getFirst().sunset()).toInstant());
            } catch (RuntimeException ignored) { }
        }
        return new Weather(value(now, "temperature", "value"), value(now, "feelsLike", "value"),
                (int) Math.round(now.path("humidity").doubleValue() * 100), value(now, "wind", "speed", "value"),
                code(now.path("condition").path("code")), day, List.copyOf(hours), List.copyOf(days), air, alerts,
                "qweather", List.copyOf(attrs));
    }

    private static void attribution(JsonNode node, List<String> out) {
        for (var a : node.path("metadata").path("attributions")) {
            String text = a.stringValue();
            if (text != null && !out.contains(text)) out.add(text);
        }
    }

    private static double value(JsonNode node, String... keys) {
        for (String key : keys) node = node.path(key);
        if (!node.isNumber()) throw new IllegalArgumentException("Missing weather field");
        return node.doubleValue();
    }

    static int code(JsonNode node) {
        int n;
        try { n = Integer.parseInt(node.stringValue()); } catch (RuntimeException ex) { return 3; }
        if (n == 100) return 0;
        if (n >= 101 && n <= 103) return 2;
        if (n >= 300 && n <= 399) return n >= 302 && n <= 304 ? 95 : 61;
        if (n >= 400 && n <= 499) return 71;
        if (n >= 500 && n <= 599) return 45;
        return 3;
    }
}
