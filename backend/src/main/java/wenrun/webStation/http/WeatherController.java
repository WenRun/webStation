package wenrun.webStation.http;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.card.CardService;
import wenrun.webStation.card.CardPluginRegistry;
import wenrun.webStation.layout.PublicNavigationMapper;
import wenrun.webStation.layout.PublicNavigationService;
import wenrun.webStation.weather.WeatherService;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class WeatherController {
    private final WeatherService weather;
    private final CardService cards;
    private final PublicNavigationService publicNavigation;
    private final PublicNavigationMapper published;
    private final CardPluginRegistry plugins;
    private final Semaphore slots = new Semaphore(8);

    /** 绑定天气供应方和卡片授权服务，天气数据始终按已保存的卡片读取。 */
    WeatherController(WeatherService weather, CardService cards, PublicNavigationService publicNavigation, PublicNavigationMapper published,
                      CardPluginRegistry plugins) {
        this.weather = weather;
        this.cards = cards;
        this.publicNavigation = publicNavigation;
        this.published = published;
        this.plugins = plugins;
    }

    /** 登录用户预览未保存的天气配置。复用卡片校验与供应方缓存，不写入工作区。 */
    @GetMapping("/api/me/weather/preview")
    WeatherService.Weather preview(@RequestParam String city, @RequestParam(defaultValue = "C") String unit,
            @RequestParam(defaultValue = "current") String style,
            @RequestParam(required = false) Double latitude, @RequestParam(required = false) Double longitude) {
        var plugin = plugins.find("weather").orElseThrow();
        if (plugin.definition().styles().stream().noneMatch(option -> option.id().equals(style))
                || (latitude == null) != (longitude == null))
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_CONFIG", "天气预览配置无效。");
        var config = tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        config.put("city", city);
        config.put("unit", unit);
        if (latitude != null) {
            config.put("latitude", latitude.doubleValue());
            config.put("longitude", longitude.doubleValue());
        }
        var normalized = plugin.normalize(config);
        // 预览与首页共用并发槽，避免编辑画布绕过外部请求并发限制。
        try {
            if (!slots.tryAcquire(30, TimeUnit.SECONDS)) return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
        try { return weather.forCard(normalized, style); }
        finally { slots.release(); }
    }

    /** 登录用户搜索城市时访问和风 GeoAPI；搜索词会发送给供应方。 */
    @GetMapping("/api/me/weather/locations")
    List<WeatherService.Location> locations(@RequestParam String q) { return weather.locations(q); }

    /** 经浏览器授权后反查当前城市。坐标仅用于本次查询，不写入卡片。 */
    @GetMapping("/api/me/weather/locate")
    List<WeatherService.Location> locate(@RequestParam double latitude, @RequestParam double longitude) {
        return weather.locate(latitude, longitude);
    }

    /** 只读取当前账号拥有的天气卡，不接受客户端传来的城市或坐标。 */
    @GetMapping("/api/me/weather")
    Map<String, WeatherService.Weather> personal(@AuthenticationPrincipal SessionIdentity identity, @RequestParam String ids) {
        var configs = new LinkedHashMap<String, WeatherConfig>();
        for (String id : ids(ids)) {
            try {
                var card = cards.read(identity, id).card();
                if ("weather".equals(card.type())) configs.put(id, new WeatherConfig(card.config(), card.style()));
            } catch (RequestFailure ex) {
                // 卡片可能刚被删除。单卡无权访问时继续处理其余卡片。
            }
        }
        return resolve(configs);
    }

    /** 访客只可读取当前已发布且在画布上的天气卡；撤回后立即失去访问权限。 */
    @GetMapping("/api/public/weather")
    Map<String, WeatherService.Weather> publicWeather(@RequestParam String ids) {
        var requested = ids(ids);
        var visible = publicNavigation.read().cards().stream().filter(c -> "weather".equals(c.type()))
                .map(PublicNavigationService.PublicCard::id).toList();
        var configs = new LinkedHashMap<String, WeatherConfig>();
        for (var card : published.findPublishedCards()) {
            if (requested.contains(card.id()) && visible.contains(card.id()) && "weather".equals(card.type()))
                configs.put(card.id(), new WeatherConfig(card.config(), card.style()));
        }
        return resolve(configs);
    }

    private List<String> ids(String raw) {
        var ids = Arrays.stream(raw.split(",", -1)).distinct().toList();
        if (ids.size() > 40 || ids.stream().anyMatch(id -> !id.matches("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")))
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "天气卡片编号不正确。");
        return ids;
    }

    private record WeatherConfig(JsonNode config, String style) {}

    private Map<String, WeatherService.Weather> resolve(Map<String, WeatherConfig> configs) {
        var result = new LinkedHashMap<String, WeatherService.Weather>();
        // 单次最多 40 张卡，全站外部请求并发限制为 8；每张卡失败时保留空结果。
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = new LinkedHashMap<String, java.util.concurrent.Future<WeatherService.Weather>>();
            configs.forEach((id, config) -> tasks.put(id, executor.submit(() -> {
                try {
                    if (!slots.tryAcquire(30, TimeUnit.SECONDS)) return null;
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return null;
                }
                try { return weather.forCard(config.config(), config.style()); }
                finally { slots.release(); }
            })));
            tasks.forEach((id, task) -> {
                try { result.put(id, task.get()); }
                catch (Exception ex) { result.put(id, null); }
            });
        }
        return result;
    }
}
