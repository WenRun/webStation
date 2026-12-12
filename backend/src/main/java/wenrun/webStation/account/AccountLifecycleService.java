package wenrun.webStation.account;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.site.SiteMapper;
import wenrun.webStation.workspace.WorkspaceMapper;
import wenrun.webStation.workspace.WorkspaceRow;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AccountLifecycleService {
    private final UserMapper users;
    private final WorkspaceMapper workspaces;
    private final SiteMapper site;
    private final AuthRateLimiter limits;
    private final TransactionTemplate transaction;
    private final PasswordEncoder encoder = AccountCredentials.passwordEncoder();

    public AccountLifecycleService(UserMapper users, WorkspaceMapper workspaces, SiteMapper site,
                                   AuthRateLimiter limits, PlatformTransactionManager transactionManager) {
        this.users = users;
        this.workspaces = workspaces;
        this.site = site;
        this.limits = limits;
        transaction = new TransactionTemplate(transactionManager);
    }

    /** 注册限流先于哈希，入库时在同一事务内确认注册开关并创建账号、工作区。 */
    public void register(String username, String password, String confirmPassword, String address) {
        limits.checkRegistration(address);
        requireOpenRegistration(site.selectRegistrationOpen());
        AccountCredentials.Username name;
        try {
            name = AccountCredentials.normalizeUsername(username);
        } catch (IllegalArgumentException rejected) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_USERNAME", rejected.getMessage());
        }
        validateNewPassword(password, confirmPassword);
        // 限制哈希并发，并在持有数据库锁之前完成耗时工作。
        limits.startPasswordCheck();
        String hash;
        try {
            hash = encoder.encode(password);
        } finally {
            limits.finishPasswordCheck();
        }

        transaction.executeWithoutResult(status -> {
            requireOpenRegistration(site.lockRegistrationOpen());
            String userId = UUID.randomUUID().toString();
            try {
                // 规范化用户名的唯一索引是并发注册的最终判定；角色固定为 MEMBER。
                users.insert(UserRow.member(userId, name.display(), name.key(), hash));
            } catch (DuplicateKeyException duplicate) {
                throw new RequestFailure(HttpStatus.CONFLICT, "USERNAME_TAKEN", "该用户名已被使用。");
            }
            workspaces.insert(new WorkspaceRow(UUID.randomUUID().toString(), userId));
        });
    }

    /** 只为当前有效会话改密，提交时用旧代数作条件，阻止迟到的请求覆盖新口令。 */
    public SessionIdentity changePassword(SessionIdentity identity, String currentPassword, String newPassword,
                                          String confirmPassword) {
        limits.checkPasswordChange(identity.userId());
        validateNewPassword(newPassword, confirmPassword);
        var user = users.selectById(identity.userId());
        if (user == null || !"ACTIVE".equals(user.getStatus()) || user.getSessionEpoch() != identity.sessionEpoch()) {
            throw staleSession();
        }

        if (!AccountCredentials.hasValidPasswordLength(currentPassword)) throw invalidCurrentPassword();
        limits.startPasswordCheck();
        String hash;
        try {
            if (!matches(currentPassword, user.getPasswordHash())) throw invalidCurrentPassword();
            hash = encoder.encode(newPassword);
        } finally {
            limits.finishPasswordCheck();
        }

        long nextEpoch = Math.addExact(identity.sessionEpoch(), 1L);
        // 令牌代数与新哈希原子生效；旧会话或并行请求不能覆盖较新的口令。
        int updated = users.update(null, Wrappers.<UserRow>lambdaUpdate()
                .eq(UserRow::getId, identity.userId())
                .eq(UserRow::getStatus, "ACTIVE")
                .eq(UserRow::getSessionEpoch, identity.sessionEpoch())
                .set(UserRow::getPasswordHash, hash)
                .set(UserRow::getSessionEpoch, nextEpoch));
        if (updated != 1) throw staleSession();
        return new SessionIdentity(identity.userId(), identity.username(), identity.role(), identity.workspaceId(), nextEpoch, identity.avatarAssetId(), identity.siteName(), identity.siteLogoUrl());
    }

    private boolean matches(String currentPassword, String hash) {
        try {
            return encoder.matches(currentPassword, hash);
        } catch (IllegalArgumentException malformedHash) {
            return false;
        }
    }

    private static void validateNewPassword(String password, String confirmation) {
        if (!AccountCredentials.hasValidPasswordLength(password)) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "密码须为 15–128 个字符。");
        }
        if (!password.equals(confirmation)) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "PASSWORD_MISMATCH", "两次输入的密码不一致。");
        }
    }

    private static void requireOpenRegistration(Boolean open) {
        if (!Boolean.TRUE.equals(open)) {
            throw new RequestFailure(HttpStatus.FORBIDDEN, "REGISTRATION_CLOSED", "站点暂未开放注册。");
        }
    }

    private static RequestFailure invalidCurrentPassword() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "当前密码不正确。");
    }

    static RequestFailure staleSession() {
        return new RequestFailure(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "会话已失效，请重新登录。");
    }
}
