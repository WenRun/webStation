package wenrun.webStation.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.CharBuffer;
import org.junit.jupiter.api.Test;

class AccountCredentialsTest {
    @Test
    void trimsAndNormalizesUsernameWithoutChangingItsDisplayCase() {
        var username = AccountCredentials.normalizeUsername("  My_Station  ");
        assertThat(username.display()).isEqualTo("My_Station");
        assertThat(username.key()).isEqualTo("my_station");
        assertThatIllegalArgumentException().isThrownBy(() -> AccountCredentials.normalizeUsername("管理员"));
        assertThatIllegalArgumentException().isThrownBy(() -> AccountCredentials.normalizeUsername("ab"));
    }

    @Test
    void validatesPasswordConfirmationAndUnicodeLengthWithoutTrimming() {
        char[] withSpaces = " ".repeat(15).toCharArray();
        AccountCredentials.validatePassword(withSpaces, withSpaces.clone());
        char[] unicode = "🪴".repeat(6).toCharArray();
        AccountCredentials.validatePassword(unicode, unicode);
        char[] tooShort = "🪴".repeat(5).toCharArray();
        assertThatIllegalArgumentException().isThrownBy(() -> AccountCredentials.validatePassword(tooShort, tooShort));
        char[] tooLong = "x".repeat(129).toCharArray();
        assertThatIllegalArgumentException().isThrownBy(() -> AccountCredentials.validatePassword(tooLong, tooLong));
        assertThatIllegalArgumentException().isThrownBy(() -> AccountCredentials.validatePassword(withSpaces, null));
        assertThatIllegalArgumentException().isThrownBy(() -> AccountCredentials.validatePassword(withSpaces, "x".repeat(15).toCharArray()));
    }

    @Test
    void producesSaltedArgon2idHashes() {
        var encoder = AccountCredentials.passwordEncoder();
        var password = CharBuffer.wrap("  Only a test password.  ");
        String hash = encoder.encode(password);
        assertThat(hash).startsWith("$argon2id$").isNotEqualTo(encoder.encode(password));
        assertThat(encoder.matches(password, hash)).isTrue();
        assertThat(encoder.matches(password.toString().strip(), hash)).isFalse();
    }
}
