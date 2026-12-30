package wenrun.webStation.media;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.media.storage.MediaStorageService;
import wenrun.webStation.media.storage.MediaStorageTypes;
import wenrun.webStation.site.SiteMapper;
import wenrun.webStation.workspace.WorkspaceAccess;

@Service
public class MediaAssetService {
    public static final int GALLERY_LIMIT = 8;
    private static final int WORKSPACE_BYTES = 12 * 1024 * 1024;
    private static final int WORKSPACE_FILES = 40;
    public static final int CARD_ICON_COUNT = 16;
    public static final int CARD_ICON_BYTES = 1024 * 1024;
    private static final int SMALL_PURPOSE_BYTES = CARD_ICON_BYTES;
    private static final int MANAGED_BYTES = 64 * 1024 * 1024;
    private static final int MANAGED_FILES = 4096;
    private final MediaAssetMapper assets;
    private final MediaStore store;
    private final SiteMapper site;
    private final WorkspaceAccess workspaces;
    private final MediaStorageService storage;
    private final TransactionTemplate transaction;
    private final Semaphore processors = new Semaphore(2);

    public MediaAssetService(MediaAssetMapper assets, MediaStore store, SiteMapper site, WorkspaceAccess workspaces,
                             MediaStorageService storage, PlatformTransactionManager transactions) {
        this.assets = assets;
        this.store = store;
        this.site = site;
        this.workspaces = workspaces;
        this.storage = storage;
        transaction = new TransactionTemplate(transactions);
    }

    public Upload upload(SessionIdentity identity, String code, String mime, long length, InputStream input) {
        var purpose = MediaPurpose.require(code);
        if (length > purpose.maxInputBytes) throw oversized(purpose);
        acquire();
        try {
            byte[] incoming = input.readNBytes(purpose.maxInputBytes + 1);
            if (incoming.length > purpose.maxInputBytes) throw oversized(purpose);
            // 解码在事务之外，完成后再复核会话与暂存配额。
            var image = normalize(incoming, mime, purpose);
            return stageAll(identity, purpose, List.of(image)).getFirst();
        } catch (IOException incomplete) {
            throw incomplete();
        } finally {
            processors.release();
        }
    }

    public List<Upload> uploadBackgrounds(SessionIdentity identity, long length, InputStream input) {
        var purpose = MediaPurpose.BACKGROUND;
        if (length > 1L + GALLERY_LIMIT * (4L + purpose.maxInputBytes)) {
            throw new RequestFailure(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_BATCH_LIMIT", "本批背景图片体积超出上限。");
        }
        acquire();
        try {
            var reader = new DataInputStream(input);
            int count = reader.readUnsignedByte();
            if (count < 1 || count > GALLERY_LIMIT) {
                throw new RequestFailure(HttpStatus.BAD_REQUEST, "IMAGE_BATCH_LIMIT", "一次请选择 1 至 8 张背景图片。");
            }
            var images = new ArrayList<Prepared>(count);
            for (int i = 0; i < count; i++) {
                int size = reader.readInt();
                if (size > purpose.maxInputBytes) throw oversized(purpose);
                if (size < 1) throw incomplete();
                byte[] bytes = reader.readNBytes(size);
                if (bytes.length != size) throw incomplete();
                images.add(normalize(bytes, "application/octet-stream", purpose));
            }
            if (reader.read() != -1) throw incomplete();
            // 所有图片均验证通过后，才在一个事务登记整批暂存。
            return stageAll(identity, purpose, images);
        } catch (IOException incomplete) {
            throw incomplete();
        } finally {
            processors.release();
        }
    }

    private static Prepared normalize(byte[] bytes, String mime, MediaPurpose purpose) {
        if (purpose == MediaPurpose.BACKGROUND) {
            var variants = ImageSanitizer.normalizeBackground(bytes, mime);
            return new Prepared(variants.desktop(), variants.mobile());
        }
        return new Prepared(ImageSanitizer.normalize(bytes, mime), null);
    }

    private void acquire() {
        if (!processors.tryAcquire()) {
            throw new RequestFailure(HttpStatus.TOO_MANY_REQUESTS, "MEDIA_BUSY", "图片正在处理中，请稍后重试。", 2L);
        }
    }

    private List<Upload> stageAll(SessionIdentity identity, MediaPurpose purpose, List<Prepared> images) {
        // 存储写入（远端是秒级网络 I/O）放在事务外，不拿站点锁等待远端；
        // 登记失败或回滚时按已写入位置回滚清理，不留孤儿版本。
        var placed = images.stream().map(image -> place(identity.workspaceId(), purpose, image)).toList();
        try {
            return transaction.execute(status -> {
                // 只有暂存登记会增加全站存量；先锁站点单例，再锁账号和工作区。
                if (site.lockSettings() == null) throw storageUnavailable();
                workspaces.lockForWrite(identity);
                long bytes = placed.stream().mapToLong(item -> item.asset().sizeBytes()
                        + (item.asset().mobileSizeBytes() == null ? 0 : item.asset().mobileSizeBytes())).sum();
                requireStorage(identity.workspaceId(), purpose, placed.size(), bytes, true);
                var uploads = new ArrayList<Upload>(placed.size());
                for (var item : placed) {
                    registerRollback(item);
                    uploads.add(upload(item));
                }
                return uploads;
            });
        } catch (RuntimeException failure) {
            placed.forEach(item -> item.cleanup().run());
            throw failure;
        }
    }

    /** 已写入存储待登记的版本：带存储位置与回滚清理动作。 */
    private record Placed(MediaAssetMapper.Asset asset, Runnable cleanup) {}

    /** 在事务外把消毒产物写入当前后端（本地盘或站点配置的图床），远端任一版本失败即清掉已传版本。 */
    private Placed place(String workspaceId, MediaPurpose purpose, Prepared image) {
        String id = UUID.randomUUID().toString();
        String type = storage.backendType();
        boolean background = purpose == MediaPurpose.BACKGROUND;
        byte[] primary = image.primary().bytes();
        byte[] mobile = image.mobile() == null ? null : image.mobile().bytes();
        if (MediaStorageService.LOCAL.equals(type)) {
            var asset = asset(id, workspaceId, purpose, image, mobile, type, null);
            try {
                store.write(asset, primary, mobile);
            } catch (IOException failed) {
                throw storageUnavailable();
            }
            return new Placed(asset, () -> store.remove(id));
        }
        var locators = new ArrayList<String>(background ? 2 : 1);
        try {
            var remote = storage.require(type);
            locators.add(remote.put(MediaPaths.objectKey(id, background, false),
                    background ? "image/jpeg" : "image/png", primary));
            if (mobile != null) {
                locators.add(remote.put(MediaPaths.objectKey(id, true, true), "image/jpeg", mobile));
            }
        } catch (RuntimeException failure) {
            cleanupLocators(type, locators);
            throw storageUnavailable();
        }
        var asset = asset(id, workspaceId, purpose, image, mobile, type, MediaStorageTypes.writeLocators(locators));
        return new Placed(asset, () -> storage.cleanupQuietly(type, asset.remoteUrl()));
    }

    private static MediaAssetMapper.Asset asset(String id, String workspaceId, MediaPurpose purpose, Prepared image,
                                                byte[] mobile, String storageType, String remoteUrl) {
        var primary = image.primary();
        return new MediaAssetMapper.Asset(id, workspaceId, purpose.code, primary.bytes().length,
                primary.width(), primary.height(), mobile == null ? null : mobile.length, storageType, remoteUrl);
    }

    /** 远端上传中断时删除已传出的版本；删除本身失败只记日志，不留死循环。 */
    private void cleanupLocators(String type, List<String> locators) {
        if (locators.isEmpty()) return;
        try {
            var remote = storage.require(type);
            for (String locator : locators) remote.delete(locator);
        } catch (RuntimeException failure) {
            // 与 cleanupQuietly 相同的兜底：对象键由随机 ID 派生，孤儿对象不影响站点运行。
        }
    }

    private void requireStorage(String workspaceId, MediaPurpose purpose, int count, long bytes, boolean staged) {
        requireStorage(workspaceId, purpose, count, bytes, staged, new MediaAssetMapper.Credit(0, 0));
    }

    private void requireStorage(String workspaceId, MediaPurpose purpose, int count, long bytes, boolean staged,
                                MediaAssetMapper.Credit credit) {
        if (count == 0) return;
        var usage = assets.measureWorkspace(workspaceId, purpose.code);
        boolean background = purpose == MediaPurpose.BACKGROUND;
        if ((staged && usage.staged() + count > (background ? GALLERY_LIMIT : 4))
                || usage.files() - credit.files() + count > WORKSPACE_FILES || usage.bytes() - credit.bytes() + bytes > WORKSPACE_BYTES
                || !background && (usage.purposeFiles() - credit.files() + count > CARD_ICON_COUNT || usage.purposeBytes() - credit.bytes() + bytes > SMALL_PURPOSE_BYTES)) {
            throw new RequestFailure(HttpStatus.CONFLICT, "MEDIA_ACCOUNT_LIMIT", "本账号的图片暂存或存量已达上限，请保存已选图片或等待清理。");
        }
        var managed = assets.measureManagedStorage();
        if (managed.files() - credit.files() + count > MANAGED_FILES || managed.bytes() - credit.bytes() + bytes > MANAGED_BYTES) {
            throw new RequestFailure(HttpStatus.CONFLICT, "MEDIA_STORAGE_LIMIT", "站点图片存量已达上限，请联系管理员。");
        }
    }

    /** 在已开启的事务内登记一个版本；导入恢复批量小且罕见，接受事务内等待远端上传。 */
    private MediaAssetMapper.Asset persist(String workspaceId, MediaPurpose purpose, Prepared image, boolean restored) {
        var placed = place(workspaceId, purpose, image);
        registerRollback(placed);
        int inserted = restored ? assets.insertRestoredIcon(placed.asset()) : assets.insertStage(placed.asset());
        if (inserted != 1) {
            placed.cleanup().run();
            throw new IllegalStateException("无法登记已校验的媒体资源。");
        }
        return placed.asset();
    }

    /** 回滚才清理已写入的版本；提交后由暂存过期与回收流程接管。 */
    private void registerRollback(Placed placed) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) placed.cleanup().run();
            }
        });
    }

    private Upload upload(Placed placed) {
        var asset = placed.asset();
        if (assets.insertStage(asset) != 1) {
            placed.cleanup().run();
            throw new IllegalStateException("无法登记已校验的媒体资源。");
        }
        return new Upload(asset.id(), MediaPaths.privateUrl(asset.id()), asset.width(), asset.height());
    }

    /** 备份也要通过同一静态 PNG 解码、尺寸与并行限制，不信任文件声明。 */
    public BackupIcon normalizeBackupIcon(byte[] png) {
        if (png.length > MediaPurpose.CARD_ICON.maxInputBytes) throw oversized(MediaPurpose.CARD_ICON);
        acquire();
        try { return new BackupIcon(ImageSanitizer.normalize(png, "image/png")); }
        finally { processors.release(); }
    }

    /** 在导出快照内只读取本人卡片当前绑定的图标，不读取暂存、头像或外观图片。 */
    public Map<String, byte[]> exportCardIcons(String workspaceId, Set<String> ids) {
        if (ids.isEmpty()) return Map.of();
        if (ids.size() > CARD_ICON_COUNT) throw backupIconUnavailable();
        var files = new LinkedHashMap<String, byte[]>();
        long bytes = 0;
        for (var asset : assets.boundCardIcons(workspaceId)) {
            if (!ids.contains(asset.id())) continue;
            byte[] content = MediaStorageService.LOCAL.equals(asset.storageType())
                    ? store.read(asset)
                    : storage.readRemote(asset.storageType(), asset.remoteUrl(), asset.id(), false);
            if (content == null || (bytes += content.length) > CARD_ICON_BYTES) throw backupIconUnavailable();
            files.put(asset.id(), content);
        }
        if (!files.keySet().equals(ids)) throw backupIconUnavailable();
        return files;
    }

    /** 预检估算替换后额度，不删除或绑定任何文件；最终恢复仍按实际释放量再次校验。 */
    public void preflightRestoreIcons(String workspaceId, Map<String, BackupIcon> icons) {
        if (icons.isEmpty()) return;
        var credit = assets.workspaceIconCredit(workspaceId);
        long bytes = icons.values().stream().mapToLong(icon -> icon.bytes().length).sum();
        requireStorage(workspaceId, MediaPurpose.CARD_ICON, icons.size(), bytes, false, credit);
    }

    /** 仅在持有站点与工作区锁的恢复事务内调用，释放被替换卡片的图标额度，失败不改变旧文件。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, String> restoreCardIcons(String workspaceId, Set<String> replaced, Map<String, BackupIcon> icons) {
        for (String id : replaced) {
            if (assets.deleteUnreferencedCardIcon(id, workspaceId) == 1) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { store.remove(id); }
                });
            }
        }
        long bytes = icons.values().stream().mapToLong(icon -> icon.bytes().length).sum();
        requireStorage(workspaceId, MediaPurpose.CARD_ICON, icons.size(), bytes, false);
        var ids = new LinkedHashMap<String, String>();
        icons.forEach((ref, icon) -> ids.put(ref, persist(workspaceId, MediaPurpose.CARD_ICON,
                new Prepared(icon.image, null), true).id()));
        return ids;
    }

    private static RequestFailure backupIconUnavailable() {
        return new RequestFailure(HttpStatus.CONFLICT, "BACKUP_ICON_UNAVAILABLE", "存在不可读取的卡片图标，无法完整导出，请检查图片后重试。");
    }

    public static final class BackupIcon {
        private final ImageSanitizer.Image image;
        private BackupIcon(ImageSanitizer.Image image) { this.image = image; }
        public byte[] bytes() { return image.bytes(); }
    }

    /** 和资料更新共用同一事务及账号锁；任何失败都回滚旧头像关联。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void replaceAvatar(SessionIdentity identity, String previousId, String requestedId) {
        if (Objects.equals(previousId, requestedId)) return;
        if (requestedId != null) bind(identity, requestedId, MediaPurpose.AVATAR);
        if (MediaPaths.validId(previousId)) assets.retireAvatar(previousId, identity.workspaceId());
    }

    /** 只有当前目标已经引用的图片才能重用；新引用必须是当前工作区、用途匹配的有效暂存。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void bindAppearance(SessionIdentity identity, String existingLogo, String logo, Set<String> previous, List<String> images) {
        if (logo != null && !Objects.equals(logo, existingLogo)) bind(identity, logo, MediaPurpose.LOGO);
        for (var id : images) if (!previous.contains(id)) bind(identity, id, MediaPurpose.BACKGROUND);
    }

    private void bind(SessionIdentity identity, String id, MediaPurpose purpose) {
        var next = MediaPaths.validId(id) ? assets.lockStage(id, identity.workspaceId(), purpose.code) : null;
        // 远端暂存刚由本服务写入且在 15 分钟窗口内，没有本地文件可核对，信任登记即可。
        if (next == null || (MediaStorageService.LOCAL.equals(next.storageType()) && !store.available(next))
                || assets.bindStage(id, identity.workspaceId(), purpose.code) != 1) throw notFound();
    }

    public Content readPrivate(SessionIdentity identity, String id, String variant) {
        if (!MediaPaths.validId(id)) throw notFound();
        return read(assets.readPrivate(id, identity.workspaceId(), identity.userId()), variant);
    }

    public Content readPublic(String id, String variant) {
        if (!MediaPaths.validId(id)) throw notFound();
        return read(assets.readPublic(id), variant);
    }

    /** 按登记的存储位置取字节：本地盘直读，远端走代理回源（带界缓存）；回源失败按 503 上抛。 */
    private Content read(MediaAssetMapper.Asset asset, String variant) {
        if (variant != null && !"mobile".equals(variant)) throw notFound();
        boolean mobile = variant != null;
        byte[] bytes;
        if (asset == null) bytes = null;
        else if (MediaStorageService.LOCAL.equals(asset.storageType())) bytes = store.read(asset, mobile);
        else bytes = storage.readRemote(asset.storageType(), asset.remoteUrl(), asset.id(), mobile);
        if (bytes == null) throw notFound();
        return new Content(bytes, asset.background() ? "image/jpeg" : "image/png");
    }

    private static RequestFailure storageUnavailable() {
        return new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_UNAVAILABLE", "图片存储暂不可用，请稍后重试。");
    }

    private static RequestFailure oversized(MediaPurpose purpose) {
        return new RequestFailure(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "此用途的原始图片不能超过 " + purpose.maxInputBytes / 1024 + " KiB。");
    }

    private static RequestFailure incomplete() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "IMAGE_UPLOAD_INCOMPLETE", "图片未上传完整或格式不正确，请重试。");
    }

    private static RequestFailure notFound() {
        return new RequestFailure(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "找不到可用的图片，若暂存已过期请重新选择。");
    }

    private record Prepared(ImageSanitizer.Image primary, ImageSanitizer.Image mobile) {
        int size() { return primary.bytes().length + (mobile == null ? 0 : mobile.bytes().length); }
    }
    public record Content(byte[] bytes, String contentType) {}
    public record Upload(String id, String url, int width, int height) {}
}
