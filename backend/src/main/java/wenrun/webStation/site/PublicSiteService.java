package wenrun.webStation.site;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import wenrun.webStation.http.RequestFailure;

@Service
public class PublicSiteService {
    // 有新的必需迁移时同步更新版本，避免未建表就被标记为就绪。
    private static final String REQUIRED_SCHEMA = "11";
    private final SiteMapper site;

    public PublicSiteService(SiteMapper site) {
        this.site = site;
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

    public boolean registrationOpen() {
        return Boolean.TRUE.equals(site.selectRegistrationOpen());
    }

    public boolean schemaReady() {
        return REQUIRED_SCHEMA.equals(site.selectSchemaVersion()) && name() != null;
    }
}
