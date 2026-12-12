package wenrun.webStation.http;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import wenrun.webStation.account.SessionIdentity;

/** 为业务用例生成真实 JDBC 会话与 Spring CSRF 凭据，不消耗同一回环地址的登录/令牌请求限流预算。 */
public final class AuthenticatedSessionFixture {
    private AuthenticatedSessionFixture() {}

    public static <S extends Session> Seed authenticated(SessionRepository<S> repository, SessionIdentity identity) {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        SessionAccessFilter.startSession(request, identity);
        var tokens = new HttpSessionCsrfTokenRepository();
        tokens.setHeaderName(SessionAccessFilter.CSRF_HEADER);
        var token = tokens.generateToken(request);
        tokens.saveToken(token, request, response);
        new XorCsrfTokenRequestAttributeHandler().handle(request, response, () -> token);
        String masked = ((CsrfToken) request.getAttribute(CsrfToken.class.getName())).getToken();
        var attributes = request.getSession(false);
        S persisted = repository.createSession();
        attributes.getAttributeNames().asIterator().forEachRemaining(name -> persisted.setAttribute(name, attributes.getAttribute(name)));
        repository.save(persisted);
        String cookie = "SESSION=" + Base64.getEncoder().encodeToString(persisted.getId().getBytes(StandardCharsets.UTF_8));
        return new Seed(cookie, masked);
    }

    public record Seed(String cookie, String token) {}
}
