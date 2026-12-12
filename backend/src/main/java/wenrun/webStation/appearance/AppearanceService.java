package wenrun.webStation.appearance;

import static wenrun.webStation.appearance.AppearanceModels.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.account.AccountSessionMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.media.MediaAssetService;
import wenrun.webStation.site.SiteMapper;
import wenrun.webStation.workspace.WorkspaceAccess;

@Service
public class AppearanceService {
    private static final String SITE = "site";
    private static final String PERSONAL = "personal";
    private final AppearanceMapper appearance;
    private final SiteMapper site;
    private final AccountSessionMapper accounts;
    private final WorkspaceAccess workspaces;
    private final MediaAssetService media;
    private final JsonMapper json;

    public AppearanceService(AppearanceMapper appearance, SiteMapper site, AccountSessionMapper accounts,
                             WorkspaceAccess workspaces, MediaAssetService media, JsonMapper json) {
        this.appearance = appearance;
        this.site = site;
        this.accounts = accounts;
        this.workspaces = workspaces;
        this.media = media;
        this.json = json;
    }

    /** 默认外观和按序图库一起读取，避免同时替换时看到不匹配的固定图。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public View effective(SessionIdentity identity) {
        var defaults = config(requiredDefaults(), SITE, true);
        return AppearanceRules.resolve(defaults, identity == null || "ADMIN".equals(identity.role()) ? null : personalConfig(identity));
    }

    public Brand publicBrand() {
        var row = requiredDefaults();
        return new Brand(row.name(), AppearanceRules.publicUrl(row.logoId()));
    }

    public record Brand(String name, String logoUrl) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Editor editor(SessionIdentity identity) { return readEditor(identity); }

    @Transactional
    public Editor save(SessionIdentity identity, Edit edit, boolean siteScope) {
        if (siteScope != "ADMIN".equals(identity.role())) {
            throw new RequestFailure(HttpStatus.FORBIDDEN, "APPEARANCE_FORBIDDEN", "当前账号不能维护此范围的外观。");
        }
        Config next = AppearanceRules.normalize(edit.config(), siteScope);
        String scope = siteScope ? SITE : identity.workspaceId();
        if (siteScope) {
            // 站点写操作沿用全站→账号锁顺序，仅从当前会话验证管理员身份。
            if (site.lockSettings() == null) throw notReady();
            if (accounts.lockActiveAdministrator(identity.userId(), identity.sessionEpoch()) == null) {
                throw new RequestFailure(HttpStatus.UNAUTHORIZED, "SESSION_CHANGED", "登录状态已变化，请重新登录。");
            }
        } else workspaces.lockForWrite(identity);
        var before = siteScope ? requiredDefaults() : appearance.personal(identity.workspaceId());
        long revision = before == null ? 0 : before.revision();
        if (edit.baseRevision() != revision) {
            throw new RequestFailure(HttpStatus.CONFLICT, "APPEARANCE_CONFLICT", "外观已被其他页面修改，请重新载入后保存。");
        }
        media.bindAppearance(identity, before == null ? null : before.logoId(), next.logoAssetId(),
                new HashSet<>(appearance.gallery(scope)), next.imageIds());
        var row = new AppearanceMapper.Row(before == null ? UUID.randomUUID().toString() : before.id(), next.name(),
                next.logoAssetId(), json.writeValueAsString(next.options()), revision + 1);
        if (siteScope) {
            if (appearance.saveDefaults(row, revision) != 1) throw new IllegalStateException("默认外观修订不一致。");
        } else appearance.savePersonal(identity.workspaceId(), row);
        appearance.clearGallery(scope);
        if (!next.imageIds().isEmpty()) {
            var items = new ArrayList<AppearanceMapper.GalleryEntry>();
            for (int i = 0; i < next.imageIds().size(); i++) items.add(new AppearanceMapper.GalleryEntry(
                    UUID.randomUUID().toString(), next.imageIds().get(i), i));
            appearance.insertGallery(scope, items);
        }
        // 外观有独立修订号，不触碰卡片工作区修订；旧媒体引用随提交立即撤销读取权限。
        return readEditor(identity);
    }

    private Editor readEditor(SessionIdentity identity) {
        var defaultsRow = requiredDefaults();
        var defaults = config(defaultsRow, SITE, true);
        var defaultView = AppearanceRules.resolve(defaults, null);
        boolean admin = "ADMIN".equals(identity.role());
        var row = admin ? defaultsRow : appearance.personal(identity.workspaceId());
        var local = admin ? defaults : config(row, identity.workspaceId(), false);
        var effective = admin ? defaultView : AppearanceRules.resolve(defaults, local);
        return new Editor(admin ? SITE : PERSONAL, row == null ? 0 : row.revision(), local, defaultView,
                effective, new SessionIdentity.Viewer(identity.username(), identity.avatarUrl(), effective.name(), effective.logoUrl()));
    }

    private Config personalConfig(SessionIdentity identity) {
        var own = appearance.personal(identity.workspaceId());
        return own == null ? null : config(own, identity.workspaceId(), false);
    }

    private Config config(AppearanceMapper.Row row, String scope, boolean defaults) {
        if (row == null) return AppearanceRules.normalize(new Config(null, null, null, null, null, null, null, null, List.of()), defaults);
        var options = json.readValue(row.options(), Options.class);
        return AppearanceRules.normalize(new Config(row.name(), row.logoId(), options.icp(), options.police(), options.visibility(),
                options.mode(), options.intervalSeconds(), options.fixedAssetId(), appearance.gallery(scope)), defaults);
    }

    private AppearanceMapper.Row requiredDefaults() {
        var row = appearance.defaults();
        if (row == null) throw notReady();
        return row;
    }

    private static RequestFailure notReady() {
        return new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "SITE_NOT_READY", "站点尚未完成数据库初始化。");
    }
}
