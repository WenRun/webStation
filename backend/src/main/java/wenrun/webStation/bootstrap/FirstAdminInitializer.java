package wenrun.webStation.bootstrap;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import wenrun.webStation.account.AccountCredentials.Username;
import wenrun.webStation.account.UserMapper;
import wenrun.webStation.account.UserRow;
import wenrun.webStation.site.SiteMapper;
import wenrun.webStation.workspace.WorkspaceMapper;
import wenrun.webStation.workspace.WorkspaceRow;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FirstAdminInitializer {
    private final UserMapper users;
    private final WorkspaceMapper workspaces;
    private final SiteMapper site;

    public FirstAdminInitializer(UserMapper users, WorkspaceMapper workspaces, SiteMapper site) {
        this.users = users;
        this.workspaces = workspaces;
        this.site = site;
    }

    @Transactional
    public void initialize(Username username, String passwordHash) {
        // 先锁定站点单例记录，再判断是否存在管理员，避免并行初始化创建两个账号。
        if (site.lockSettings() == null) {
            throw new InitializationRejected("站点尚未建立，请先执行 migrate。");
        }
        if (users.selectCount(Wrappers.<UserRow>lambdaQuery().eq(UserRow::getRole, "ADMIN")) != 0L) {
            throw new InitializationRejected("首个管理员已经初始化，不会创建或覆盖账号。");
        }
        if (users.selectCount(Wrappers.<UserRow>lambdaQuery().eq(UserRow::getUsernameKey, username.key())) != 0L) {
            throw new InitializationRejected("该用户名已被使用。");
        }

        String userId = UUID.randomUUID().toString();
        String workspaceId = UUID.randomUUID().toString();
        // 账号、工作区和展示来源必须同时落库；任一步失败都回滚。
        users.insert(UserRow.firstAdministrator(userId, username.display(), username.key(), passwordHash));
        workspaces.insert(new WorkspaceRow(workspaceId, userId));
        if (site.assignPublishingWorkspace(workspaceId) != 1) {
            throw new InitializationRejected("站点展示工作区已经指定，未修改数据。");
        }
    }

    public static class InitializationRejected extends RuntimeException {
        public InitializationRejected(String message) {
            super(message);
        }
    }
}
