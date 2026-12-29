package wenrun.webStation.transfer;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.card.CardMapper;
import wenrun.webStation.card.CardRow;
import wenrun.webStation.card.CardRules;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.layout.GridRules;
import wenrun.webStation.layout.LayoutMapper;
import wenrun.webStation.media.MediaAssetService;
import wenrun.webStation.media.MediaPaths;
import wenrun.webStation.site.SiteMapper;
import wenrun.webStation.workspace.WorkspaceAccess;

@Service
public class WorkspaceTransferService {
    private static final int TTL_SECONDS = 15 * 60;
    private static final long MAX_STAGED_BYTES = 64L * 1024 * 1024;
    private static final int MAX_JOBS = 256;
    private static final int MAX_WORKSPACE_JOBS = 8;
    private final WorkspaceAccess workspaces;
    private final SiteMapper site;
    private final CardMapper cards;
    private final LayoutMapper layout;
    private final CardRules rules;
    private final MediaAssetService media;
    private final ImportJobMapper jobs;
    private final ImportStageStore store;
    private final WorkspaceBackupCodec codec;
    private final TransactionTemplate transaction;
    private final Semaphore transfers = new Semaphore(2);

    public WorkspaceTransferService(WorkspaceAccess workspaces, SiteMapper site, CardMapper cards, LayoutMapper layout,
                                    CardRules rules, MediaAssetService media, ImportJobMapper jobs, ImportStageStore store,
                                    WorkspaceBackupCodec codec, PlatformTransactionManager manager) {
        this.workspaces = workspaces;
        this.site = site;
        this.cards = cards;
        this.layout = layout;
        this.rules = rules;
        this.media = media;
        this.jobs = jobs;
        this.store = store;
        this.codec = codec;
        transaction = new TransactionTemplate(manager);
    }

    /** 同一数据库快照内读取本人已保存的全部卡片、布局和允许的图标。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public byte[] export(SessionIdentity identity) {
        acquire();
        try {
            workspaces.revision(identity);
            String workspaceId = identity.workspaceId();
            var own = cards.findWorkspaceCards(workspaceId);
            var iconRefs = new LinkedHashMap<String, String>();
            var cardRefs = new LinkedHashMap<String, String>();
            var contents = new ArrayList<WorkspaceArchive.Card>();
            for (var row : own) {
                String cardRef = "card-" + (contents.size() + 1);
                cardRefs.put(row.getId(), cardRef);
                String iconRef = row.getIconAssetId() == null ? null
                        : iconRefs.computeIfAbsent(row.getIconAssetId(), key -> "icon-" + (iconRefs.size() + 1));
                // 只投影备份白名单，不写实体、公开许可、帐号、草稿或任何站点设置；外观定制是卡片的一部分，随备份携带。
                contents.add(new WorkspaceArchive.Card(cardRef, row.getType(), row.getConfigVersion(), row.getTitle(),
                        row.getStyle(), row.getConfig(), row.getAppearance(), iconRef));
            }
            var positions = layout.findSavedPositions(workspaceId).stream().map(item -> new WorkspaceArchive.Position(
                    cardRefs.get(item.cardId()), item.x(), item.y(), item.w(), item.h())).toList();
            var files = media.exportCardIcons(workspaceId, iconRefs.keySet());
            var icons = iconRefs.entrySet().stream().map(entry -> new WorkspaceArchive.Asset(entry.getValue(), WorkspaceBackupCodec.PNG,
                    Base64.getEncoder().encodeToString(files.get(entry.getKey())))).toList();
            return codec.write(new WorkspaceArchive(WorkspaceBackupCodec.FORMAT, WorkspaceBackupCodec.VERSION,
                    GridRules.COLUMNS, contents, positions, icons));
        } finally { transfers.release(); }
    }

    public Preview preview(SessionIdentity identity, long length, InputStream input) {
        acquire();
        try {
            // 不在持锁期间解析上传或解码图片；只暂存已验证、去掉原始容器元数据的文档。
            var verified = codec.verify(WorkspaceBackupCodec.receive(length, input), identity.workspaceId());
            byte[] sanitized = codec.write(verified.document());
            return transaction.execute(status -> stage(identity, verified, sanitized));
        } finally { transfers.release(); }
    }

    private Preview stage(SessionIdentity identity, WorkspaceBackupCodec.Prepared verified, byte[] bytes) {
        lockSite();
        long revision = workspaces.lockForWrite(identity);
        String workspaceId = identity.workspaceId(), actor = identity.userId();
        media.preflightRestoreIcons(workspaceId, verified.icons());
        var old = jobs.ownedPending(workspaceId, actor);
        if (!old.isEmpty()) {
            jobs.deleteOwnedPending(workspaceId, actor);
            afterCommit(() -> old.forEach(store::remove));
        }
        var usage = jobs.usage();
        if (usage.jobs() >= MAX_JOBS || usage.bytes() + bytes.length > MAX_STAGED_BYTES
                || jobs.countWorkspace(workspaceId) >= MAX_WORKSPACE_JOBS) {
            throw new RequestFailure(HttpStatus.CONFLICT, "IMPORT_STORAGE_LIMIT", "备份暂存空间已满，请稍后再试。");
        }
        String id = UUID.randomUUID().toString();
        var job = new ImportJobMapper.Job(id, revision, digest(bytes), bytes.length, "PREVIEWED", null,
                verified.cards().size(), verified.positions().size(), verified.icons().size(), false);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                // 明确回滚才删除新文件，未知结果交由过期或孤立文件清理。
                if (status == STATUS_ROLLED_BACK) store.remove(id);
            }
        });
        try { store.write(id, bytes); }
        catch (IOException unavailable) { throw storageUnavailable(); }
        if (jobs.insertPreview(job, workspaceId, actor) != 1) throw new IllegalStateException("无法登记恢复预检单。");
        return new Preview(id, revision, TTL_SECONDS, job.cardCount(), job.placedCount(), job.cardCount() - job.placedCount(),
                job.iconCount(), cards.measureUsage(workspaceId).cardCount(), layout.findSavedPositions(workspaceId).size());
    }

    public Restored commit(SessionIdentity identity, String id, boolean confirm) {
        if (!confirm) throw new RequestFailure(HttpStatus.BAD_REQUEST, "IMPORT_CONFIRM_REQUIRED", "请明确确认整体替换个人配置。");
        if (!MediaPaths.validId(id)) throw notFound();
        acquire();
        try {
            var initial = availableJob(jobs.findOwned(id, identity.workspaceId(), identity.userId()));
            var loaded = initial.committed() ? null : load(identity, initial);
            return transaction.execute(status -> restore(identity, id, initial, loaded));
        } finally { transfers.release(); }
    }

    private Loaded load(SessionIdentity identity, ImportJobMapper.Job job) {
        try {
            byte[] bytes = store.read(job.id(), job.sizeBytes());
            if (bytes == null || !digest(bytes).equals(job.digest())) return new Loaded(null, changedPayload());
            return new Loaded(codec.verify(bytes, identity.workspaceId()), null);
        } catch (IOException missing) {
            return new Loaded(null, changedPayload());
        } catch (RequestFailure invalid) {
            return new Loaded(null, invalid);
        }
    }

    private Restored restore(SessionIdentity identity, String id, ImportJobMapper.Job initial, Loaded loaded) {
        // 站点锁保护全局媒体配额，与上传一致；账号→工作区→预检单依序锁定，不需要锁上架目录。
        lockSite();
        long current = workspaces.lockForWrite(identity);
        String workspaceId = identity.workspaceId(), actor = identity.userId();
        var job = availableJob(jobs.lockOwned(id, workspaceId, actor));
        // 先在锁内读取已提交结果。并发重试时即使暂存已删、工作区修订已推进，也不重复恢复。
        if (job.committed()) return result(job, Objects.requireNonNull(job.resultRevision()));
        workspaces.requireRevision(current, job.baseRevision());
        if (loaded == null || !job.digest().equals(initial.digest())) throw changedPayload();
        if (loaded.failure() != null) throw loaded.failure();
        var prepared = loaded.prepared();
        rules.checkQuota(prepared.cards().size(), prepared.cardBytes());
        var replaced = ownedIconIds(cards.findWorkspaceCards(workspaceId));
        layout.deleteWorkspacePositions(workspaceId);
        cards.deleteWorkspaceCards(workspaceId);
        // 仅释放旧卡片已不再引用的本人图标，再重新分配 ID。任何失败回滚旧关联和新登记。
        var icons = media.restoreCardIcons(workspaceId, replaced, prepared.icons());
        var imported = prepared.cards().stream().map(card -> {
            if (card.iconRef() != null) card.row().bindRestoredIcon(icons.get(card.iconRef()));
            return card.row();
        }).toList();
        if (!imported.isEmpty() && cards.insertNewCards(imported) != imported.size()) throw incompleteRestore();
        var positions = prepared.positions();
        if (!positions.isEmpty() && layout.insertPositions(workspaceId, positions) != positions.size()) throw incompleteRestore();
        long revision = workspaces.advance(identity, current);
        if (jobs.markCommitted(id, workspaceId, actor, revision) != 1) throw incompleteRestore();
        afterCommit(() -> store.remove(id));
        return result(job, revision);
    }

    private static Set<String> ownedIconIds(List<CardRow> cards) {
        return cards.stream().map(CardRow::getIconAssetId).filter(MediaPaths::validId).collect(Collectors.toSet());
    }

    private void lockSite() {
        if (site.lockSettings() == null) throw storageUnavailable();
    }

    private void acquire() {
        if (!transfers.tryAcquire()) throw new RequestFailure(HttpStatus.TOO_MANY_REQUESTS, "BACKUP_BUSY", "备份处理暂忙，请稍后重试。", 2L);
    }

    private static void afterCommit(Runnable cleanup) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { cleanup.run(); }
        });
    }

    private static ImportJobMapper.Job availableJob(ImportJobMapper.Job job) {
        if (job == null) throw notFound();
        if (job.expired()) throw new RequestFailure(HttpStatus.GONE, "IMPORT_EXPIRED", "预检单已过期，请重新预检备份。");
        return job;
    }

    private static Restored result(ImportJobMapper.Job job, long revision) {
        return new Restored(job.id(), revision, job.cardCount(), job.placedCount(), job.cardCount() - job.placedCount(), job.iconCount());
    }

    private static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException missing) { throw new IllegalStateException("SHA-256 不可用。", missing); }
    }

    private static RequestFailure notFound() {
        return new RequestFailure(HttpStatus.NOT_FOUND, "IMPORT_NOT_FOUND", "预检单不存在或已被替换，请重新预检。");
    }
    private static RequestFailure changedPayload() {
        return new RequestFailure(HttpStatus.CONFLICT, "IMPORT_PAYLOAD_CHANGED", "备份暂存不可用或已变化，请重新预检。");
    }
    private static RequestFailure storageUnavailable() {
        return new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "IMPORT_STORAGE_UNAVAILABLE", "备份暂存不可用，请稍后重试。");
    }
    private static IllegalStateException incompleteRestore() { return new IllegalStateException("恢复写入未完整完成。"); }

    private record Loaded(WorkspaceBackupCodec.Prepared prepared, RequestFailure failure) {}
    public record Preview(String id, long baseRevision, int expiresInSeconds, int cardCount, int placedCount,
                          int unplacedCount, int iconCount, long replaceCardCount, int replacePlacedCount) {}
    public record Restored(String id, long revision, int cardCount, int placedCount, int unplacedCount, int iconCount) {}
}
