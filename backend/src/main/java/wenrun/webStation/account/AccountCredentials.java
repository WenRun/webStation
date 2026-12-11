package wenrun.webStation.account;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

public final class AccountCredentials {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{3,32}");

    private AccountCredentials() {
    }

    public static Username normalizeUsername(String input) {
        String display = input == null ? "" : input.strip();
        if (!USERNAME.matcher(display).matches()) {
            throw new IllegalArgumentException("用户名须为 3–32 位英文字母、数字或下划线。");
        }
        // 展示保留大小写，数据库唯一键统一转小写且不受机器语言环境影响。
        return new Username(display, display.toLowerCase(Locale.ROOT));
    }

    public static void validatePassword(char[] password, char[] confirmation) {
        if (password == null || confirmation == null) {
            throw new IllegalArgumentException("未读取到完整口令，已取消初始化。");
        }
        // 按 Unicode 码点计数，不修剪密码中的空格。
        int length = Character.codePointCount(password, 0, password.length);
        if (length < 15 || length > 128) {
            throw new IllegalArgumentException("密码须为 15–128 个字符。");
        }
        if (!Arrays.equals(password, confirmation)) {
            throw new IllegalArgumentException("两次输入的密码不一致。");
        }
    }

    public static PasswordEncoder passwordEncoder() {
        // Argon2id 使用随机盐，单次哈希的内存开销约 19 MiB。
        return new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);
    }

    public static boolean hasValidPasswordLength(String password) {
        if (password == null) return false;
        int length = password.codePointCount(0, password.length());
        return length >= 15 && length <= 128;
    }

    public record Username(String display, String key) {
    }
}
