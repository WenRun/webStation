package wenrun.webStation.media;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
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
import wenrun.webStation.site.SiteMapper;
import wenrun.webStation.workspace.WorkspaceAccess;

@Service
public class MediaAssetService {
    public static final int GALLERY_LIMIT = 8;
    private static final int WORKSPACE_BYTES = 12 * 1024 * 1024;
    private static final int WORKSPACE_FILES = 40;
    private static final int SMALL_PURPOSE_BYTES = 1024 * 1024;
    private static final int MANAGED_BYTES = 64 * 1024 * 1024;
    private static final int MANAGED_FILES = 4096;
    private final MediaAssetMapper assets;
    private final MediaStore store;
    private final SiteMapper site;
    private final WorkspaceAccess workspaces;
    private final TransactionTemplate transaction;
    private final Semaphore processors = new Semaphore(2);

    public MediaAssetService(MediaAssetMapper assets, MediaStore store, SiteMapper site, WorkspaceAccess workspaces,
                             PlatformTransactionManager transactions) {
        this.assets = assets;
        this.store = store;
        this.site = site;
        this.workspaces = workspaces;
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
        return transaction.execute(status -> {
            // 只有暂存登记会增加全站存量；先锁站点单例，再锁账号和工作区。
            if (site.lockSettings() == null) throw storageUnavailable();
            workspaces.lockForWrite(identity);
            long bytes = images.stream().mapToLong(Prepared::size).sum();
            int count = images.size();
            var usage = assets.measureWorkspace(identity.workspaceId(), purpose.code);
            boolean background = purpose == MediaPurpose.BACKGROUND;
            if (usage.staged() + count > (background ? GALLERY_LIMIT : 4) || usage.files() + count > WORKSPACE_FILES
                    || usage.bytes() + bytes > WORKSPACE_BYTES
                    || !background && (usage.purposeFiles() + count > 16 || usage.purposeBytes() + bytes > SMALL_PURPOSE_BYTES)) {
                throw new RequestFailure(HttpStatus.CONFLICT, "MEDIA_ACCOUNT_LIMIT", "本账号的图片暂存或存量已达上限，请保存已选图片或等待清理。");
            }
            var managed = assets.measureManagedStorage();
            if (managed.files() + count > MANAGED_FILES || managed.bytes() + bytes > MANAGED_BYTES) {
                throw new RequestFailure(HttpStatus.CONFLICT, "MEDIA_STORAGE_LIMIT", "站点图片存量已达上限，请联系管理员。");
            }
            return images.stream().map(image -> stage(identity, purpose, image)).toList();
        });
    }

    private Upload stage(SessionIdentity identity, MediaPurpose purpose, Prepared image) {
        String id = UUID.randomUUID().toString();
        var file = image.primary();
        byte[] mobile = image.mobile() == null ? null : image.mobile().bytes();
        var asset = new MediaAssetMapper.Asset(id, identity.workspaceId(), purpose.code, file.bytes().length,
                file.width(), file.height(), mobile == null ? null : mobile.length);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                // 确认回滚才删除文件；任一版本写入失败也清除已经落盘的版本。
                if (status == STATUS_ROLLED_BACK) store.remove(id);
            }
        });
        try {
            store.write(asset, file.bytes(), mobile);
        } catch (IOException failed) {
            throw storageUnavailable();
        }
        if (assets.insertStage(asset) != 1) throw new IllegalStateException("无法登记已校验的媒体资源。");
        return new Upload(id, MediaPaths.privateUrl(id), file.width(), file.height());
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
        if (next == null || !store.available(next) || assets.bindStage(id, identity.workspaceId(), purpose.code) != 1) throw notFound();
    }

    public Content readPrivate(SessionIdentity identity, String id, String variant) {
        if (!MediaPaths.validId(id)) throw notFound();
        return read(assets.readPrivate(id, identity.workspaceId(), identity.userId()), variant);
    }

    public Content readPublic(String id, String variant) {
        if (!MediaPaths.validId(id)) throw notFound();
        return read(assets.readPublic(id), variant);
    }

    private Content read(MediaAssetMapper.Asset asset, String variant) {
        if (variant != null && !"mobile".equals(variant)) throw notFound();
        byte[] bytes = asset == null ? null : store.read(asset, variant != null);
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
