package wenrun.webStation.media.storage;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.admin.AdminMapper;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.site.PublicSiteService;
import wenrun.webStation.site.SiteMapper;

/**
 * 图床配置与远端存储的汇合点：加载/保存 site_settings.media_storage，
 * 按配置构建并缓存 {@link MediaStorage} 客户端，为代理读取提供带界缓存的回源。
 * 配置对象整体保留（切回本地不清旧连接信息），保存走管理事务、提交后才刷新进程内缓存。
 */
@Service
public class MediaStorageService {
    private static final Logger log = LoggerFactory.getLogger(MediaStorageService.class);
    private static final Duration REFRESH_INTERVAL = Duration.ofSeconds(30);
    public static final String LOCAL = "local";

    private final SiteMapper site;
    private final AdminMapper admin;
    private final JsonMapper json;
    private final PublicSiteService siteStatus;
    private final RemoteMediaCache cache = new RemoteMediaCache();
    private volatile Snapshot snapshot;
    private volatile Instant nextCheck = Instant.EPOCH;

    MediaStorageService(SiteMapper site, AdminMapper admin, JsonMapper json, PublicSiteService siteStatus) {
        this.site = site;
        this.admin = admin;
        this.json = json;
        this.siteStatus = siteStatus;
    }

    private record Snapshot(MediaStorageTypes.Config config, Map<String, MediaStorage> clients) {
        static Snapshot of(MediaStorageTypes.Config config) { return new Snapshot(config, new HashMap<>()); }
    }

    /** 当前生效的后端类型；未配置或 backend=none 返回 local，本地盘路径不经此类。 */
    public String backendType() {
        var config = current();
        return config.configured() ? config.backend() : LOCAL;
    }

    /** 按类型解析存储客户端；配置里缺对应分节（如已删除旧图床配置）视为图床暂不可用。 */
    public MediaStorage require(String type) {
        var config = current();
        var storage = clientFor(type, config);
        if (storage == null) throw unavailable();
        return storage;
    }

    private MediaStorage clientFor(String type, MediaStorageTypes.Config config) {
        var live = snapshot;
        if (live != null && live.config() == config) {
            synchronized (live) {
                var existing = live.clients().get(type);
                if (existing != null) return existing;
            }
        }
        MediaStorage built = build(type, config);
        if (built == null) return null;
        // 客户端缓存挂在配置快照上，配置更换即整体失效，避免旧连接信息被复用。
        if (live != null && live.config() == config) {
            synchronized (live) { live.clients().putIfAbsent(type, built); }
            return live.clients().get(type);
        }
        return built;
    }

    private MediaStorage build(String type, MediaStorageTypes.Config config) {
        return switch (type) {
            case MediaStorageTypes.S3 -> config.s3() == null ? null : new S3Storage(config.s3());
            case MediaStorageTypes.WEBDAV -> config.webdav() == null ? null : new WebDavStorage(config.webdav());
            case MediaStorageTypes.IMAGEHOST -> config.imagehost() == null ? null : new ImageHostStorage(config.imagehost(), json);
            default -> throw unavailable();
        };
    }

    /**
     * 远端代理读取：按登记的定位符数组取版本（主版本在前、背景移动版在后），
     * 先查进程内缓存再回源；对象不存在返回 null 由调用方按 404 处理，回源失败按 503 处理。
     */
    public byte[] readRemote(String type, String remoteUrlJson, String assetId, boolean mobile) {
        var locators = locators(remoteUrlJson);
        int index = mobile ? 1 : 0;
        if (index >= locators.size()) return null;
        String key = assetId + (mobile ? ":m" : ":p");
        byte[] cached = cache.get(key);
        if (cached != null) return cached;
        byte[] bytes = require(type).get(locators.get(index));
        if (bytes == null) return null;
        cache.put(key, bytes);
        return bytes;
    }

    /**
     * 删除一张图片的全部远端版本；返回 false 表示图床不支持删除（远端文件保留），
     * 抛出异常表示本次未删成（调用方记日志留待排查）。登记缺失时视为无需删除。
     */
    public boolean deleteRemote(String type, String remoteUrlJson) {
        var locators = locators(remoteUrlJson);
        if (locators.isEmpty()) return true;
        var storage = require(type);
        if (!storage.canDelete()) return false;
        for (String locator : locators) storage.delete(locator);
        return true;
    }

    /** 上传事务回滚时的兜底清理：尽力删除已传出的远端版本，失败仅记日志。 */
    public void cleanupQuietly(String type, String remoteUrlJson) {
        try {
            deleteRemote(type, remoteUrlJson);
        } catch (RuntimeException failure) {
            log.warn("回滚清理远端版本未完成（{}）。", failure.getMessage());
        }
    }

    /**
     * 在管理事务内保存新配置：解析、与已存配置合并密钥、整体校验后写库；
     * 提交成功才刷新进程内缓存，回滚不产生任何效果。返回合并结果与是否发生变化。
     */
    public UpdateResult update(JsonNode submitted) {
        var merged = MediaStorageTypes.merge(current(), MediaStorageTypes.parse(submitted));
        MediaStorageTypes.validate(merged);
        String stored = MediaStorageTypes.storedJson(merged).toString();
        String previous = raw();
        if (stored.equals(previous)) return new UpdateResult(merged, false);
        admin.updateMediaStorage(stored);
        // 与业务写入同一事务：提交后才让新配置对上传和读取生效。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { apply(merged); }
        });
        return new UpdateResult(merged, true);
    }

    /** 管理页读取：完整配置但密钥只回显 xxxSet 布尔值。 */
    public JsonNode maskedView() {
        return MediaStorageTypes.maskedJson(current());
    }

    /** 含密钥的当前配置，仅供服务端合并提交与连通性探测使用，不进入任何响应或日志。 */
    public MediaStorageTypes.Config currentConfig() {
        return current();
    }

    /** 用提交前的配置做 put→get→delete 回环探测；连接或权限问题会反映在失败阶段上。 */
    public Probe probe(MediaStorageTypes.Config config) {
        String type = config.configured() ? config.backend() : null;
        if (type == null) return new Probe(false, "backend");
        String key = "media/.probe/" + UUID.randomUUID() + ".txt";
        byte[] payload = "webStation 图床连通性检查".getBytes(StandardCharsets.UTF_8);
        try {
            var storage = clientFor(type, config);
            if (storage == null) return new Probe(false, "backend");
            String locator = storage.put(key, "text/plain", payload);
            if (locator == null) return new Probe(false, "put");
            byte[] echoed = storage.get(locator);
            if (echoed == null || !java.util.Arrays.equals(echoed, payload)) return new Probe(false, "get");
            if (storage.canDelete()) storage.delete(locator);
            return new Probe(true, null);
        } catch (RuntimeException failure) {
            log.info("图床连通性检查未通过（{}）。", failure.getMessage());
            return new Probe(false, null);
        }
    }

    public record UpdateResult(MediaStorageTypes.Config config, boolean changed) {}
    public record Probe(boolean ok, String failedStage) {}

    /** 定位符数组按登记时写入的 JSON 解析；登记损坏按无需定位处理（读取 404、回收跳过）。 */
    private List<String> locators(String remoteUrlJson) {
        if (remoteUrlJson == null || remoteUrlJson.isBlank()) return List.of();
        try {
            JsonNode node = json.readTree(remoteUrlJson);
            if (!node.isArray()) return List.of();
            var locators = new ArrayList<String>(node.size());
            node.forEach(item -> {
                if (item.isString() && !item.stringValue().isBlank()) locators.add(item.stringValue());
            });
            return locators;
        } catch (RuntimeException malformed) {
            return List.of();
        }
    }

    private MediaStorageTypes.Config current() {
        var live = snapshot;
        if (live == null || Instant.now().isAfter(nextCheck)) refresh();
        return snapshot == null ? MediaStorageTypes.Config.empty() : snapshot.config();
    }

    private synchronized void refresh() {
        if (snapshot != null && !Instant.now().isAfter(nextCheck)) return;
        MediaStorageTypes.Config config = null;
        try {
            // /readyz 未通过时表可能还没迁移，先按未配置处理，迁移完成后自动生效。
            if (siteStatus.schemaReady()) {
                String raw = raw();
                if (raw != null) {
                    try {
                        config = MediaStorageTypes.parse(json.readTree(raw));
                    } catch (RuntimeException malformed) {
                        // 库里的配置由本服务写入并校验过，出现解析失败只可能是手工改动，按未配置降级。
                        log.warn("图床配置无法解析，已按本地磁盘处理。");
                    }
                }
            }
        } catch (RuntimeException unavailable) {
            log.warn("图床配置读取暂不可用，已按本地磁盘处理。");
        }
        snapshot = Snapshot.of(config == null ? MediaStorageTypes.Config.empty() : config);
        nextCheck = Instant.now().plus(REFRESH_INTERVAL);
    }

    private void apply(MediaStorageTypes.Config config) {
        synchronized (this) {
            snapshot = Snapshot.of(config);
            nextCheck = Instant.now().plus(REFRESH_INTERVAL);
        }
    }

    private String raw() {
        try {
            return site.selectMediaStorage();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static RequestFailure unavailable() {
        return new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_UNAVAILABLE", "图片存储暂不可用，请稍后重试。");
    }
}
