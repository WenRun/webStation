package wenrun.webStation.site;

import org.springframework.stereotype.Service;

@Service
public class PublicSiteService {
    // 有新的必需迁移时同步更新版本，避免未建表就被标记为就绪。
    private static final String REQUIRED_SCHEMA = "3";
    private final SiteMapper site;

    public PublicSiteService(SiteMapper site) {
        this.site = site;
    }

    public String name() {
        return site.selectPublicSiteName();
    }

    public boolean registrationOpen() {
        return Boolean.TRUE.equals(site.selectRegistrationOpen());
    }

    public boolean schemaReady() {
        return REQUIRED_SCHEMA.equals(site.selectSchemaVersion()) && name() != null;
    }
}
