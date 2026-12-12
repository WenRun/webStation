package wenrun.webStation.account;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.media.MediaAssetService;
import wenrun.webStation.media.MediaPaths;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AccountProfileService {
    private static final String DOMAIN_LABEL = "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?";
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@"
            + DOMAIN_LABEL + "(?:\\." + DOMAIN_LABEL + ")+");
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9][0-9 -]*[0-9]");

    private final UserProfileMapper profiles;
    private final AccountSessionMapper accounts;
    private final MediaAssetService media;

    public AccountProfileService(UserProfileMapper profiles, AccountSessionMapper accounts, MediaAssetService media) {
        this.profiles = profiles;
        this.accounts = accounts;
        this.media = media;
    }

    public Profile profile(SessionIdentity identity) {
        return toProfile(identity, findProfile(identity.userId()));
    }

    /** 在本人账号的锁范围内按需建档或部分更新，保留未提交字段并防止并发建档。 */
    @Transactional
    public Profile update(SessionIdentity identity, Edit edit) {
        String email = edit.hasEmail() ? normalizeEmail(edit.email()) : null;
        String phone = edit.hasPhone() ? normalizePhone(edit.phone()) : null;
        // 锁定本人账号，防止已撤销的会话继续写入，也避免首次并发编辑重复创建资料。
        String userId = accounts.lockActiveAccount(identity.userId(), identity.sessionEpoch());
        if (userId == null) throw AccountLifecycleService.staleSession();
        UserProfileRow existing = findProfile(userId);
        String nextEmail = edit.hasEmail() ? email : existing == null ? null : existing.getEmail();
        String nextPhone = edit.hasPhone() ? phone : existing == null ? null : existing.getPhone();
        String previousAvatar = existing == null ? null : existing.getAvatarAssetId();
        String nextAvatar = edit.hasAvatar() ? edit.avatarAssetId() : previousAvatar;
        if (edit.hasAvatar()) media.replaceAvatar(identity, previousAvatar, nextAvatar);
        if (existing == null) {
            profiles.insert(new UserProfileRow(UUID.randomUUID().toString(), userId, nextEmail, nextPhone, nextAvatar));
        } else {
            profiles.update(null, Wrappers.<UserProfileRow>lambdaUpdate().eq(UserProfileRow::getUserId, userId)
                    .set(edit.hasEmail(), UserProfileRow::getEmail, nextEmail)
                    .set(edit.hasPhone(), UserProfileRow::getPhone, nextPhone)
                    .set(edit.hasAvatar(), UserProfileRow::getAvatarAssetId, nextAvatar));
        }
        return new Profile(identity.username(), nextEmail, nextPhone, MediaPaths.privateUrl(nextAvatar), identity.siteName(), identity.siteLogoUrl());
    }

    private UserProfileRow findProfile(String userId) {
        return profiles.selectOne(Wrappers.<UserProfileRow>lambdaQuery().eq(UserProfileRow::getUserId, userId));
    }

    private static Profile toProfile(SessionIdentity identity, UserProfileRow row) {
        return new Profile(identity.username(), row == null ? null : row.getEmail(), row == null ? null : row.getPhone(),
                row == null ? null : MediaPaths.privateUrl(row.getAvatarAssetId()), identity.siteName(), identity.siteLogoUrl());
    }

    static String normalizeEmail(String input) {
        String email = normalizeOptional(input);
        if (email == null) return null;
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) throw invalidEmail();
        String mailbox = email.substring(0, email.indexOf('@'));
        if (mailbox.startsWith(".") || mailbox.endsWith(".") || mailbox.contains("..")) throw invalidEmail();
        return email;
    }

    static String normalizePhone(String input) {
        String phone = normalizeOptional(input);
        if (phone == null) return null;
        long digits = phone.chars().filter(c -> c >= '0' && c <= '9').count();
        if (phone.length() > 32 || digits < 7 || digits > 15 || !PHONE.matcher(phone).matches()) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_PHONE", "手机号格式不正确，可包含国家或地区代码。");
        }
        return phone;
    }

    private static String normalizeOptional(String input) {
        if (input == null) return null;
        String value = input.strip();
        return value.isEmpty() ? null : value;
    }

    private static RequestFailure invalidEmail() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "邮箱格式不正确。");
    }

    public record Edit(boolean hasEmail, String email, boolean hasPhone, String phone, boolean hasAvatar, String avatarAssetId) {}
    public record Profile(String username, String email, String phone, String avatarUrl, String siteName, String siteLogoUrl) {}
}
