package wenrun.webStation.admin;

import wenrun.webStation.account.AccountSessionMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.admin.AdminMapper.AuditEntry;
import wenrun.webStation.admin.AdminMapper.UserSummary;
import wenrun.webStation.card.PluginCatalogService;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.layout.LayoutService;
import wenrun.webStation.media.storage.MediaStorageService;
import wenrun.webStation.media.storage.MediaStorageTypes;
import wenrun.webStation.site.SiteMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AdminService {
    private static final Logger log = LoggerFactory.getLogger(AdminService.class);
    private final AdminMapper admin;
    private final SiteMapper site;
    private final AccountSessionMapper accounts;
    private final PluginCatalogService catalog;
    private final LayoutService layouts;
    private final MediaStorageService storage;
    private final wenrun.webStation.weather.QWeatherSettings qweather;
    private final TransactionTemplate transaction;
    private final TransactionTemplate failureAuditTransaction;

    public AdminService(AdminMapper admin, SiteMapper site, AccountSessionMapper accounts,
                        PlatformTransactionManager manager, PluginCatalogService catalog,
                        LayoutService layouts, MediaStorageService storage, wenrun.webStation.weather.QWeatherSettings qweather) {
        this.admin = admin;
        this.site = site;
        this.accounts = accounts;
        this.catalog = catalog;
        this.layouts = layouts;
        this.storage = storage;
        this.qweather = qweather;
        transaction = new TransactionTemplate(manager);
        failureAuditTransaction = new TransactionTemplate(manager);
        failureAuditTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public SiteSettings siteSettings() {
        Boolean open = admin.siteSettings();
        if (open == null) throw siteNotReady();
        return new SiteSettings(open, storage.maskedView());
    }

    /**
     * 站点设置写入：注册开关与图床配置可同时提交，写入和审计要么一起成功，要么一起回滚；
     * 提交相同的值不写库也不记审计。图床配置的解析、密钥合并与校验收敛在 media/storage 包。
     */
    public SiteSettings updateSite(SessionIdentity actor, String requestId, Boolean registrationOpen,
                                   JsonNode mediaStorage) {
        var registration = registrationOpen == null ? null : new Action("REGISTRATION_UPDATE", null);
        var storageUpdate = mediaStorage == null ? null : new Action("MEDIA_STORAGE_UPDATE", null);
        var actions = new ArrayList<Action>();
        if (registration != null) actions.add(registration);
        if (storageUpdate != null) actions.add(storageUpdate);
        return change(actor, requestId, actions, () -> {
            var old = siteSettings();
            boolean open = registrationOpen == null ? old.registrationOpen() : registrationOpen;
            JsonNode mediaStorageView = null;
            if (registration != null && old.registrationOpen() != open) {
                admin.updateSite(open);
                audit(actor, requestId, registration, "SUCCESS", "OK");
            }
            if (storageUpdate != null) {
                var result = storage.update(mediaStorage);
                if (result.changed()) audit(actor, requestId, storageUpdate, "SUCCESS", "OK");
                // 提交前的响应直接用本次合并结果，不能读事务后缓存，否则图床配置回显滞后一拍。
                mediaStorageView = MediaStorageTypes.maskedJson(result.config());
            }
            return new SiteSettings(open, mediaStorageView != null ? mediaStorageView : storage.maskedView());
        });
    }

    /** 和风配置与审计在同一事务提交，审计不包含凭据。 */
    public wenrun.webStation.weather.QWeatherSettings.View updateWeather(SessionIdentity actor, String requestId, JsonNode input) {
        var action = new Action("QWEATHER_UPDATE", null);
        return change(actor, requestId, List.of(action), () -> {
            var result = qweather.update(input);
            audit(actor, requestId, action, "SUCCESS", "OK");
            return result;
        });
    }

    /** 用提交的图床配置（密钥留空沿用已存值）做连通性回环探测；只验证连接，不落库不审计。 */
    public MediaStorageService.Probe probeMediaStorage(JsonNode mediaStorage) {
        var merged = MediaStorageTypes.merge(storage.currentConfig(), MediaStorageTypes.parse(mediaStorage));
        MediaStorageTypes.validate(merged);
        return storage.probe(merged);
    }

    /** 按站点、管理员、目录、访客工作区的顺序加锁。发布与成功审计一起提交，不记录卡片内容。 */
    public LayoutService.Saved publishGuest(SessionIdentity actor, String requestId, LayoutService.Save input) {
        var action = new Action("GUEST_LAYOUT_PUBLISH", null);
        return change(actor, requestId, List.of(action), () -> {
            var saved = layouts.publishGuest(actor, input);
            audit(actor, requestId, action, "SUCCESS", "OK");
            return saved;
        });
    }

    public List<PluginCatalogService.Entry> plugins() { return catalog.adminList(); }

    public PluginCatalogService.Entry savePluginDefaults(SessionIdentity actor, String requestId, String type, long revision,
                                                          PluginCatalogService.Patch patch) {
        var action = new Action("PLUGIN_DEFAULTS_UPDATE", null, catalog.auditType(type));
        return change(actor, requestId, List.of(action), () -> {
            var saved = catalog.changeDefaults(type, revision, patch);
            audit(actor, requestId, action, "SUCCESS", "OK");
            return saved;
        });
    }

    public PluginCatalogService.Entry savePluginListing(SessionIdentity actor, String requestId, String type, long revision,
                                                         boolean listed, boolean confirmed) {
        return saveTemplateListings(actor, requestId, Map.of(type, revision), listed, confirmed).getFirst();
    }

    /** 单项与批量上下架共用授权、事务和审计。按模板键排序加锁，任一项修订冲突时整批回滚。 */
    public List<PluginCatalogService.Entry> saveTemplateListings(SessionIdentity actor, String requestId,
            Map<String, Long> revisions, boolean listed, boolean confirmed) {
        var keys = revisions.keySet().stream().sorted().toList();
        var actions = keys.stream().map(key -> new Action(listed ? "PLUGIN_RELIST" : "PLUGIN_DELIST", null, catalog.auditType(key))).toList();
        return change(actor, requestId, actions, () -> {
            var result = new ArrayList<PluginCatalogService.Entry>();
            for (int i = 0; i < keys.size(); i++) {
                String key = keys.get(i);
                long revision = revisions.get(key);
                var saved = catalog.changeListing(key, revision, listed, confirmed);
                if (saved.revision() != revision) audit(actor, requestId, actions.get(i), "SUCCESS", "OK");
                result.add(saved);
            }
            return result;
        });
    }

    /**
     * 为管理后台分页搜索账号。列表受搜索词和分页限制，前端数不出全站有几个启用中的管理员，
     * 所以由这里附带「唯一启用中管理员」的 id（没有或不止一个时为 null），界面把那一行的操作换成说明文字。
     * 能否停用以 {@link #updateUserStatus} 里的校验为准，这个字段只影响显示，不参与授权判断。
     */
    public UsersPage users(String search, int page, int size) {
        String key = search.strip().toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z0-9_]{0,32}")) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_SEARCH", "请输入最多 32 位字母、数字或下划线搜索用户名。");
        }
        int offset = pageOffset(page, size);
        Page<UserSummary> result = pageOf(admin.users(key, size + 1, offset), page, size);
        List<String> active = admin.activeAdminIds();
        return new UsersPage(result.items(), result.page(), result.size(), result.hasMore(), active.size() == 1 ? active.get(0) : null);
    }

    /** 账号分页；lastActiveAdminId 见 {@link #users}。 */
    public record UsersPage(List<UserSummary> items, int page, int size, boolean hasMore, String lastActiveAdminId) {}

    public Page<AuditEntry> auditEntries(int page, int size) {
        int offset = pageOffset(page, size);
        return pageOf(admin.audit(size + 1, offset), page, size);
    }

    /** 在管理操作的串行锁内判定最后一个管理员，避免并行请求同时停用所有管理员。 */
    public void updateUserStatus(SessionIdentity actor, String requestId, String requestedId, String status) {
        var action = new Action("ACCOUNT_STATUS_UPDATE", userId(requestedId));
        change(actor, requestId, List.of(action), () -> {
            if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
                throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT_STATUS", "无效的账号状态。");
            }
            var user = target(action);
            if (user.status().equals(status)) return null;
            if ("DISABLED".equals(status) && "ADMIN".equals(user.role()) && "ACTIVE".equals(user.status())
                    && admin.activeAdminCount() <= 1) {
                throw new RequestFailure(HttpStatus.CONFLICT, "LAST_ACTIVE_ADMIN", "不能停用最后一个有效管理员。");
            }
            // 停用和恢复均推进代数，不能因恢复账号而重新启用旧会话。
            admin.updateStatus(user.id(), status);
            audit(actor, requestId, action, "SUCCESS", "OK");
            return null;
        });
    }

    /** 推进目标账号的代数，不枚举或删除各设备会话，下次授权检查统一失效。 */
    public void revokeSessions(SessionIdentity actor, String requestId, String requestedId) {
        var action = new Action("SESSIONS_REVOKE", userId(requestedId));
        change(actor, requestId, List.of(action), () -> {
            admin.revokeSessions(target(action).id());
            audit(actor, requestId, action, "SUCCESS", "OK");
            return null;
        });
    }

    private <T> T change(SessionIdentity actor, String requestId, List<Action> actions, Supplier<T> work) {
        try {
            return transaction.execute(status -> {
                // 与站点开关、初始化和其他管理写入串行。总是先锁站点，再锁账号。
                if (site.lockSettings() == null) throw siteNotReady();
                if (accounts.lockActiveAdministrator(actor.userId(), actor.sessionEpoch()) == null) {
                    throw new RequestFailure(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "会话已失效，请重新登录。");
                }
                return work.get();
            });
        } catch (RuntimeException failure) {
            // 业务与成功审计同事务；业务回滚后独立记录失败，不存原始请求或异常文本。
            String code = failure instanceof RequestFailure problem ? problem.code()
                    : failure instanceof DataAccessException ? "DATABASE_UNAVAILABLE" : "INTERNAL_ERROR";
            try {
                failureAuditTransaction.executeWithoutResult(status ->
                        actions.forEach(action -> audit(actor, requestId, action, "FAILED", code)));
            } catch (RuntimeException auditFailure) {
                log.warn("无法写入管理失败审计，请求 {}（{}）", requestId, auditFailure.getClass().getSimpleName());
            }
            throw failure;
        }
    }

    private void audit(SessionIdentity actor, String requestId, Action action, String outcome, String code) {
        admin.addAudit(UUID.randomUUID().toString(), actor.userId(), actor.username(), action.code(), action.userId(),
                outcome, code, requestId, action.pluginType());
    }

    private UserSummary target(Action action) {
        var user = action.userId() == null ? null : admin.lockUser(action.userId());
        if (user == null) throw new RequestFailure(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "账号不存在。");
        return user;
    }

    private static String userId(String input) {
        if (input.length() != 36) return null;
        try {
            String canonical = UUID.fromString(input).toString();
            return canonical.equalsIgnoreCase(input) ? canonical : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static RequestFailure siteNotReady() {
        return new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "SITE_NOT_READY", "站点设置暂不可用。");
    }

    private static int pageOffset(int page, int size) {
        if (page < 1 || page > 10_000 || size < 1 || size > 100) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "分页参数不正确。");
        }
        return (page - 1) * size;
    }

    private static <T> Page<T> pageOf(List<T> rows, int page, int size) {
        return new Page<>(List.copyOf(rows.subList(0, Math.min(size, rows.size()))), page, size, rows.size() > size);
    }

    private record Action(String code, String userId, String pluginType) {
        Action(String code, String userId) { this(code, userId, null); }
    }
    /** mediaStorage 是脱敏后的配置视图：密钥只有 xxxSet 布尔值，明文永不出站。 */
    public record SiteSettings(boolean registrationOpen, JsonNode mediaStorage) {}
    public record Page<T>(List<T> items, int page, int size, boolean hasMore) {}
}
