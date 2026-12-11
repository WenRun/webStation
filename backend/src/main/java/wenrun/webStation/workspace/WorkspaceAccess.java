package wenrun.webStation.workspace;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import wenrun.webStation.account.AccountSessionMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.http.RequestFailure;

/** 卡片与布局共用归属、加锁顺序和工作区修订号。调用方负责事务边界。 */
@Component
public class WorkspaceAccess {
    private final WorkspaceMapper workspaces;
    private final AccountSessionMapper accounts;

    public WorkspaceAccess(WorkspaceMapper workspaces, AccountSessionMapper accounts) {
        this.workspaces = workspaces;
        this.accounts = accounts;
    }

    public long revision(SessionIdentity identity) {
        Long revision = workspaces.findOwnedRevision(identity.workspaceId(), identity.userId());
        if (revision == null) throw staleSession();
        return revision;
    }

    public long lockForWrite(SessionIdentity identity) {
        // 先锁账号核验代数，再锁本人工作区。改密/撤销与写入串行化，卡片与布局不能交叉提交。
        if (accounts.lockActiveAccount(identity.userId(), identity.sessionEpoch()) == null) throw staleSession();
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
