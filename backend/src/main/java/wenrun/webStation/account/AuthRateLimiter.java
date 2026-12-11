package wenrun.webStation.account;

import wenrun.webStation.http.RequestFailure;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.concurrent.Semaphore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AuthRateLimiter {
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private final FixedWindow loginAddresses;
    private final FixedWindow loginAccounts;
    private final FixedWindow registrationAddresses;
    private final FixedWindow registrationTotal;
    private final FixedWindow passwordChangeAccounts;
    private final FixedWindow csrfAddresses;
    private final FixedWindow csrfTotal;
    private final Semaphore passwordChecks;

    public AuthRateLimiter() {
        this(Clock.systemUTC(), 4096, 40, 6, 90, 600, 2);
    }

    AuthRateLimiter(Clock clock, int keyLimit, int addressLimit, int accountLimit,
                    int csrfAddressLimit, int csrfTotalLimit, int parallelHashes) {
        loginAddresses = new FixedWindow(clock, keyLimit, addressLimit);
        loginAccounts = new FixedWindow(clock, keyLimit, accountLimit);
        registrationAddresses = new FixedWindow(clock, keyLimit, 10);
        registrationTotal = new FixedWindow(clock, 1, 60);
        passwordChangeAccounts = new FixedWindow(clock, keyLimit, accountLimit);
        csrfAddresses = new FixedWindow(clock, keyLimit, csrfAddressLimit);
        csrfTotal = new FixedWindow(clock, 1, csrfTotalLimit);
        passwordChecks = new Semaphore(parallelHashes);
    }

    public void checkLogin(String address, String usernameKey) {
        loginAddresses.take(address);
        if (usernameKey != null) loginAccounts.take(usernameKey);
    }

    public void checkCsrf(String address) {
        // 限制匿名领令牌所建立的短期会话，避免只给登录密码检查设上限。
        csrfAddresses.take(address);
        csrfTotal.take("all");
    }

    void checkRegistration(String address) {
        registrationAddresses.take(address);
        registrationTotal.take("all");
    }

    void checkPasswordChange(String userId) {
        passwordChangeAccounts.take(userId);
    }

    void startPasswordCheck() {
        // 三类口令操作共用内存开销上限；无空闲名额就拒绝，不让请求线程排队消耗资源。
        if (!passwordChecks.tryAcquire()) throw limited(1);
    }

    void finishPasswordCheck() {
        passwordChecks.release();
    }

    private static RequestFailure limited(long seconds) {
        return new RequestFailure(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "尝试次数过多，请稍后再试。", seconds);
    }

    private static final class FixedWindow {
        private final Clock clock;
        private final int keyLimit;
        private final int attemptLimit;
        private final LinkedHashMap<String, Window> windows = new LinkedHashMap<>();

        private FixedWindow(Clock clock, int keyLimit, int attemptLimit) {
            this.clock = clock;
            this.keyLimit = keyLimit;
            this.attemptLimit = attemptLimit;
        }

        private synchronized void take(String key) {
            Instant now = clock.instant();
            while (!windows.isEmpty() && !now.isBefore(windows.firstEntry().getValue().endsAt())) {
                windows.pollFirstEntry();
            }
            Window existing = windows.get(key);
            if (existing == null) {
                // 容量已满时不逐出仍有效的记录，避免轮换用户名绕过限流。
                if (windows.size() == keyLimit) throw limited(secondsUntil(now, windows.firstEntry().getValue()));
                windows.put(key, new Window(now.plus(WINDOW), 1));
            } else {
                if (existing.attempts() >= attemptLimit) throw limited(secondsUntil(now, existing));
                windows.put(key, new Window(existing.endsAt(), existing.attempts() + 1));
            }
        }

        private long secondsUntil(Instant now, Window window) {
            return Math.max(1, (Duration.between(now, window.endsAt()).toMillis() + 999) / 1000);
        }

        private record Window(Instant endsAt, int attempts) {}
    }
}
