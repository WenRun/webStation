package wenrun.webStation.http;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.web.http.CookieSerializer;

class SessionCookiePolicyTest {
    @Test
    void productionAlwaysSetsSecureHostOnlyCookie() {
        assertThat(cookie("127.0.0.1", "prod")).contains("Secure", "HttpOnly", "SameSite=Lax", "Path=/")
                .doesNotContain("Domain=");
        assertThat(cookie("127.0.0.1", "prod", "dev")).contains("Secure");
    }

    @Test
    void developmentHttpExceptionRequiresLoopbackBinding() {
        assertThat(cookie("127.0.0.1", "dev")).contains("HttpOnly", "SameSite=Lax").doesNotContain("Secure");
        assertThat(cookie("0.0.0.0", "dev")).contains("Secure");
    }

    private String cookie(String bind, String... profiles) {
        var environment = new MockEnvironment().withProperty("server.address", bind);
        environment.setActiveProfiles(profiles);
        var response = new MockHttpServletResponse();
        new SecurityConfiguration().sessionCookieSerializer(environment).writeCookieValue(
                new CookieSerializer.CookieValue(new MockHttpServletRequest(), response, "session-fixture"));
        return response.getHeader("Set-Cookie");
    }
}
