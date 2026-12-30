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

    /** 只有管理员能获取站点工作区。访客浏览另走只读白名单查询。 */
    public WorkspaceMapper.Guest guest(SessionIdentity identity, boolean lock) {
        if (!"ADMIN".equals(identity.role())) {
            throw new RequestFailure(HttpStatus.FORBIDDEN, "FORBIDDEN", "仅管理员可以配置访客工作区。");
        }
        var guest = lock ? workspaces.lockGuest() : workspaces.findGuest();
        if (guest == null) throw new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "GUEST_UNAVAILABLE", "访客工作区尚未就绪。");
        return guest;
    }

    public long advanceGuest(WorkspaceMapper.Guest guest) {
        if (workspaces.advanceGuest(guest.id(), guest.revision()) != 1) {
            throw new IllegalStateException("未能推进访客工作区修订号。");
        }
        return guest.revision() + 1;
    }

    public long revision(SessionIdentity identity) {
        Long revision = workspaces.findOwnedRevision(identity.workspaceId(), identity.userId());
        if (revision == null) throw staleSession();
        return revision;
    }

    public long lockForWrite(SessionIdentity identity) {
        lockWriterAccount(identity);
        return lockOwnedWorkspace(identity);
    }

    /** 新建流程在账号锁后、工作区锁前取得组件目录共享锁；调用方必须在同一事务内完成。 */
    public void lockWriterAccount(SessionIdentity identity) {
        String account = accounts.lockActiveAccount(identity.userId(), identity.sessionEpoch());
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
