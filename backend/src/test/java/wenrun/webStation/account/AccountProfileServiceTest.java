package wenrun.webStation.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import wenrun.webStation.http.RequestFailure;
import org.junit.jupiter.api.Test;

class AccountProfileServiceTest {
    @Test
    void normalizesOptionalContactsWithoutVerifyingOrChangingTheirOwnership() {
        assertThat(AccountProfileService.normalizeEmail("  example+work@example.test  ")).isEqualTo("example+work@example.test");
        assertThat(AccountProfileService.normalizeEmail("\t ")).isNull();
        assertThat(AccountProfileService.normalizePhone("  +86 138-0013-8000 ")).isEqualTo("+86 138-0013-8000");
        assertThat(AccountProfileService.normalizePhone(null)).isNull();
    }

    @Test
    void rejectsInvalidContactFormats() {
        assertThatThrownBy(() -> AccountProfileService.normalizeEmail("a..b@example.test"))
                .isInstanceOfSatisfying(RequestFailure.class, error -> assertThat(error.code()).isEqualTo("INVALID_EMAIL"));
        assertThatThrownBy(() -> AccountProfileService.normalizePhone("+1 123abc5678"))
                .isInstanceOfSatisfying(RequestFailure.class, error -> assertThat(error.code()).isEqualTo("INVALID_PHONE"));
    }
}
