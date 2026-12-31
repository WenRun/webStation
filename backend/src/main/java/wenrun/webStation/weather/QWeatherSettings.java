package wenrun.webStation.weather;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.admin.AdminMapper;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.site.SiteMapper;

/** 凭据只在服务端读取；管理接口始终返回脱敏视图。 */
@Service
public class QWeatherSettings {
    private final SiteMapper site;
    private final AdminMapper admin;
    private final JsonMapper json;

    public QWeatherSettings(SiteMapper site, AdminMapper admin, JsonMapper json) {
        this.site = site;
        this.admin = admin;
        this.json = json;
    }

    public record Config(boolean enabled, String host, String key, int perMinute) {
        @Override public String toString() { return "QWeatherConfig[redacted]"; }
    }
    public record View(boolean enabled, String host, boolean keySet, int perMinute) {}

    public Config current() {
        String raw = site.selectQWeatherSettings();
        if (raw == null) return new Config(false, "", "", 30);
        try {
            var node = json.readTree(raw);
            return new Config(node.path("enabled").asBoolean(), node.path("host").stringValue(),
                    node.path("key").stringValue(), node.path("perMinute").intValue());
        } catch (RuntimeException ex) { throw invalid(); }
    }

    public View view() { return view(current()); }
    private static View view(Config c) { return new View(c.enabled(), c.host(), c.key() != null && !c.key().isBlank(), c.perMinute()); }

    /** 在管理事务内合并空密钥并校验专属域名，禁止任意 URL 和重定向目标。 */
    public View update(JsonNode input) {
        if (input == null || !input.isObject() || input.size() != 4
                || !input.path("enabled").isBoolean() || !input.path("host").isString()
                || !input.path("key").isString() || !input.path("perMinute").isIntegralNumber()) throw invalid();
        var old = current();
        String host = input.path("host").stringValue().strip().toLowerCase(java.util.Locale.ROOT);
        String key = input.path("key").stringValue().strip();
        if (key.isEmpty() && !host.equals(old.host()) && old.key() != null && !old.key().isEmpty()) throw invalid();
        if (key.isEmpty()) key = old.key();
        boolean enabled = input.path("enabled").asBoolean();
        int limit = input.path("perMinute").intValue();
        if ((!host.isEmpty() && !validHost(host)) || key == null || key.length() > 256
                || key.codePoints().anyMatch(Character::isISOControl) || limit < 1 || limit > 6000
                || (enabled && (host.isEmpty() || key.isEmpty()))) throw invalid();
        var config = new Config(enabled, host, key, limit);
        admin.updateQWeather(json.writeValueAsString(config));
        return view(config);
    }

    static boolean validHost(String host) {
        // 只允许控制台分配的专属域名，禁止端口、路径、凭据和公共旧域名。
        return host != null && host.length() <= 253
                && host.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*\\.qweatherapi\\.com");
    }

    private static RequestFailure invalid() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "QWEATHER_CONFIG_INVALID", "请检查和风天气 API Host、密钥和每分钟限额。");
    }
}
