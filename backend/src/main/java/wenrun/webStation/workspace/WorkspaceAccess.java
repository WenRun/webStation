package wenrun.webStation.workspace;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import wenrun.webStation.account.AccountSessionMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.site.PublicationAccess;

/** 卡片与布局共用归属、加锁顺序和工作区修订号。调用方负责事务边界。 */
@Component
public class WorkspaceAccess {
    private final WorkspaceMapper workspaces;
    private final AccountSessionMapper accounts;
    private final PublicationAccess publication;

    public WorkspaceAccess(WorkspaceMapper workspaces, AccountSessionMapper accounts, PublicationAccess publication) {
        this.workspaces = workspaces;
        this.accounts = accounts;
        this.publication = publication;
    }

    public boolean canPublish(SessionIdentity identity) { return publication.canPublish(identity); }

    public long revision(SessionIdentity identity) {
        Long revision = workspaces.findOwnedRevision(identity.workspaceId(), identity.userId());
        if (revision == null) throw staleSession();
        return revision;
    }

    public long lockForWrite(SessionIdentity identity) {
        return lockForWrite(identity, false);
    }

    public long lockForWrite(SessionIdentity identity, boolean changesPublication) {
        lockWriterAccount(identity, changesPublication);
        return lockOwnedWorkspace(identity);
    }

    /** 新建流程在账号锁后、工作区锁前取得组件目录共享锁；调用方必须在同一事务内完成。 */
    public void lockWriterAccount(SessionIdentity identity, boolean changesPublication) {
        if (changesPublication) publication.lockPublishingWorkspace(identity);
        // 顺序为展示来源（有公开改动时）→ 账号 → 目录（有新增时）→ 工作区。
        // 在事务内重验管理员身份与会话代数，不相信旧权限。
        String account = changesPublication ? accounts.lockActiveAdministrator(identity.userId(), identity.sessionEpoch())
                : accounts.lockActiveAccount(identity.userId(), identity.sessionEpoch());
        if (account == null) throw staleSession();
    }

    /** 必须在同一事务先锁定操作账号，防止改变全站加锁顺序。 */
    public long lockOwnedWorkspace(SessionIdentity identity) {
        Long revision = workspaces.lockOwnedRevision(identity.workspaceId(), identity.userId());
        if (revision == null) throw staleSession();
        return revision;
    }

    public void requireRevision(long revision, long baseRevision) {
        if (baseRevision != revision) {
            throw new RequestFailure(HttpStatus.CONFLICT, "REVISION_CONFLICT", "工作区已变更，请读取最新资料后重新操作。");
        }
    }

    /** 须在工作区加锁的同一事务中调用。未能推进修订号时，回滚此前的所有写入。 */
    public long advance(SessionIdentity identity, long revision) {
        if (workspaces.advanceRevision(identity.workspaceId(), identity.userId(), revision) != 1) {
            throw new IllegalStateException("未能推进工作区修订号。");
        }
        return revision + 1;
    }

    private static RequestFailure staleSession() {
        return new RequestFailure(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "会话已失效，请重新登录。");
    }
}
