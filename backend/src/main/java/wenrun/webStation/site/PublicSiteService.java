package wenrun.webStation.site;

import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.http.RequestFailure;

@Service
public class PublicSiteService {
    // 有新的必需迁移时同步更新版本，避免未建表就被标记为就绪。
    private static final String REQUIRED_SCHEMA = "10";
    private final SiteMapper site;
    private final JsonMapper json;

    public PublicSiteService(SiteMapper site, JsonMapper json) {
        this.site = site;
        this.json = json;
    }

    public String name() {
        return site.selectPublicSiteName();
    }

    public String requireName() {
        String name = name();
        if (name == null) {
            throw new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "SITE_NOT_READY", "站点尚未完成数据库初始化。");
        }
        return name;
    }

    /** 供已登录页面读取管理员保存的标准化来源，不从请求头判断网络或授权。 */
    public List<String> lanOrigins() {
        String stored = site.selectLanOrigins();
        if (stored == null) return List.of();
        var data = json.readTree(stored);
        if (!data.isArray()) return List.of();
        List<String> origins = new ArrayList<>(data.size());
        for (var value : data) if (value.isString()) origins.add(value.stringValue());
        return List.copyOf(origins);
    }

    public boolean registrationOpen() {
        return Boolean.TRUE.equals(site.selectRegistrationOpen());
    }

    public boolean schemaReady() {
        return REQUIRED_SCHEMA.equals(site.selectSchemaVersion()) && name() != null;
    }
}
