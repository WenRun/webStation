package wenrun.webStation.media;

import java.io.IOException;
import java.io.InputStream;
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
    private static final int WORKSPACE_BYTES = 1024 * 1024;
    private static final int WORKSPACE_STAGED = 4;
    private static final int WORKSPACE_FILES = 16;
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
        if (!processors.tryAcquire()) {
            throw new RequestFailure(HttpStatus.TOO_MANY_REQUESTS, "MEDIA_BUSY", "图片正在处理中，请稍后重试。", 2L);
        }
        try {
            byte[] incoming = input.readNBytes(purpose.maxInputBytes + 1);
            if (incoming.length > purpose.maxInputBytes) throw oversized(purpose);
            // 解码在事务之外，占用有界内存；完成后再复核会话与暂存配额。
            var image = ImageSanitizer.normalize(incoming, mime);
            return transaction.execute(status -> stage(identity, purpose, image));
        } catch (IOException incomplete) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "IMAGE_UPLOAD_INCOMPLETE", "图片未上传完整，请重试。");
        } finally {
            processors.release();
        }
    }

    private Upload stage(SessionIdentity identity, MediaPurpose purpose, ImageSanitizer.Image image) {
        // 只有暂存登记会增加全站存量；先锁站点单例，再锁账号和工作区，与其他管理写入顺序一致。
        if (site.lockSettings() == null) throw storageUnavailable();
        workspaces.lockForWrite(identity);
        var usage = assets.measureWorkspace(identity.workspaceId());
        if (usage.staged() >= WORKSPACE_STAGED || usage.files() >= WORKSPACE_FILES || usage.bytes() + image.png().length > WORKSPACE_BYTES) {
            throw new RequestFailure(HttpStatus.CONFLICT, "MEDIA_ACCOUNT_LIMIT", "本账号的图片暂存或存量已达上限，请保存已选图片或等待清理。");
        }
        var managed = assets.measureManagedStorage();
        if (managed.files() >= MANAGED_FILES || managed.bytes() + image.png().length > MANAGED_BYTES) {
            throw new RequestFailure(HttpStatus.CONFLICT, "MEDIA_STORAGE_LIMIT", "站点图片存量已达上限，请联系管理员。");
        }
        String id = UUID.randomUUID().toString();
        var asset = new MediaAssetMapper.Asset(id, identity.workspaceId(), purpose.code, image.png().length, image.width(), image.height());
        try {
            store.write(id, image.png());
        } catch (IOException failed) {
            throw storageUnavailable();
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                // 明确回滚才移除；提交状态未知时留给有宽限期的孤立文件回收。
                if (status == STATUS_ROLLED_BACK) store.remove(id);
            }
        });
        if (assets.insertStage(asset) != 1) throw new IllegalStateException("无法登记已校验的媒体资源。");
        return new Upload(id, MediaPaths.privateUrl(id), image.width(), image.height());
    }

    /** 和资料更新共用同一事务及账号锁；提交前旧头像仍有效，任何失败都回滚关联。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void replaceAvatar(SessionIdentity identity, String previousId, String requestedId) {
        if (java.util.Objects.equals(previousId, requestedId)) return;
        if (requestedId != null) {
            var next = MediaPaths.validId(requestedId) ? assets.lockAvatarStage(requestedId, identity.workspaceId()) : null;
            if (next == null || !store.available(next)) throw notFound();
            if (assets.bindAvatar(requestedId, identity.workspaceId()) != 1) throw notFound();
        }
        if (MediaPaths.validId(previousId)) assets.retireAvatar(previousId, identity.workspaceId());
    }

    public byte[] readPrivate(SessionIdentity identity, String id) {
        if (!MediaPaths.validId(id)) throw notFound();
        return read(assets.readPrivate(id, identity.workspaceId(), identity.userId()));
    }

    public byte[] readPublic(String id) {
        if (!MediaPaths.validId(id)) throw notFound();
        return read(assets.readPublic(id));
    }

    private byte[] read(MediaAssetMapper.Asset asset) {
        byte[] bytes = asset == null ? null : store.read(asset);
        if (bytes == null) throw notFound();
        return bytes;
    }

    private static RequestFailure storageUnavailable() {
        return new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_UNAVAILABLE", "图片存储暂不可用，请稍后重试。");
    }

    private static RequestFailure oversized(MediaPurpose purpose) {
        return new RequestFailure(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "此用途的原始图片不能超过 " + purpose.maxInputBytes / 1024 + " KiB。");
    }

    private static RequestFailure notFound() {
        return new RequestFailure(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "找不到可用的图片，若暂存已过期请重新选择。");
    }

    public record Upload(String id, String url, int width, int height) {}
}
