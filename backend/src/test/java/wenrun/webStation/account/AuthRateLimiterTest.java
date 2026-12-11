package wenrun.webStation.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import wenrun.webStation.http.RequestFailure;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class AuthRateLimiterTest {
    @Test
    void limitsAccountsAcrossAddressesAndAddressesAcrossAccounts() {
        var limiter = new AuthRateLimiter(new TestClock(), 8, 2, 2, 8, 8, 2);
        limiter.checkLogin("a", "same-user");
        limiter.checkLogin("b", "same-user");
        assertLimited(() -> limiter.checkLogin("c", "same-user"));
        limiter.checkLogin("a", "another-user");
        assertLimited(() -> limiter.checkLogin("a", "third-user"));
    }

    @Test
    void doesNotEvictAnActiveWindowAndCanReuseCapacityAfterExpiry() {
        var clock = new TestClock();
        var limiter = new AuthRateLimiter(clock, 1, 1, 1, 1, 1, 1);
        limiter.checkLogin("a", null);
        assertLimited(() -> limiter.checkLogin("b", null));
        assertLimited(() -> limiter.checkLogin("a", null));
        clock.now = clock.now.plusSeconds(60);
        limiter.checkLogin("b", null);
    }

    @Test
    void capsCsrfIssuanceAndConcurrentPasswordChecks() {
        var limiter = new AuthRateLimiter(new TestClock(), 8, 2, 2, 2, 2, 2);
        limiter.checkCsrf("a");
        limiter.checkCsrf("b");
        assertLimited(() -> limiter.checkCsrf("c"));

        limiter.startPasswordCheck();
        limiter.startPasswordCheck();
        assertLimited(limiter::startPasswordCheck);
        limiter.finishPasswordCheck();
        limiter.startPasswordCheck();
    }

    @Test
    void boundsRegistrationsAndPasswordChangesSeparatelyFromLogin() {
        var limiter = new AuthRateLimiter(new TestClock(), 16, 2, 2, 8, 8, 2);
        for (int i = 0; i < 10; i++) limiter.checkRegistration("a");
        assertLimited(() -> limiter.checkRegistration("a"));
        limiter.checkRegistration("b");
        limiter.checkPasswordChange("same-user");
        limiter.checkPasswordChange("same-user");
        assertLimited(() -> limiter.checkPasswordChange("same-user"));
        limiter.checkLogin("a", "same-user");
    }

    private static void assertLimited(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(RequestFailure.class, failure -> {
            assertThat(failure.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(failure.retryAfterSeconds()).isPositive();
        });
    }

    private static final class TestClock extends Clock {
        private Instant now = Instant.ofEpochSecond(1_000);

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
