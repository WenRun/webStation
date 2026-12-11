package wenrun.webStation.account;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import wenrun.webStation.http.RequestFailure;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class LoginService {
    private final UserMapper users;
    private final AccountSessionMapper identities;
    private final AuthRateLimiter limits;
    private final PasswordEncoder encoder = AccountCredentials.passwordEncoder();
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    public LoginService(UserMapper users, AccountSessionMapper identities, AuthRateLimiter limits) {
        this.users = users;
        this.identities = identities;
        this.limits = limits;
    }

    /** 先做来源与账号限流，再校验哈希和账号状态，只返回服务端解析的授权身份。 */
    public SessionIdentity authenticate(String username, String password, String address) {
        String key;
        try {
            key = AccountCredentials.normalizeUsername(username).key();
        } catch (IllegalArgumentException rejected) {
            limits.checkLogin(address, null);
            throw badCredentials();
        }
        limits.checkLogin(address, key);
        if (!AccountCredentials.hasValidPasswordLength(password)) throw badCredentials();

        UserRow user = users.selectOne(Wrappers.<UserRow>lambdaQuery().eq(UserRow::getUsernameKey, key));
        // 未知账号也做一次哈希校验，停用与错误凭据统一拒绝。
        limits.startPasswordCheck();
        boolean matches;
        try {
            matches = encoder.matches(password, user == null ? dummyHash : user.getPasswordHash());
        } catch (IllegalArgumentException malformedHash) {
            throw badCredentials();
        } finally {
            limits.finishPasswordCheck();
        }
        if (!matches || user == null || !"ACTIVE".equals(user.getStatus())) throw badCredentials();

        // 哈希验证期间账号可能被停用或推进会话代数，在签发会话前再核验。
        SessionIdentity identity = identities.findActiveIdentity(user.getId(), user.getSessionEpoch());
        if (identity == null) throw badCredentials();
        return identity;
    }

    private static RequestFailure badCredentials() {
        return new RequestFailure(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "用户名或密码错误。");
    }
}
