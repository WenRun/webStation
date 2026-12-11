package wenrun.webStation.http;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import wenrun.webStation.account.SessionIdentity;

/** 为不验证登录流程的用例生成真实 JDBC 会话；不消耗同一回环地址的登录限流预算。 */
public final class AuthenticatedSessionFixture {
    private AuthenticatedSessionFixture() {}

    public static <S extends Session> String cookie(SessionRepository<S> repository, SessionIdentity identity) {
        var request = new MockHttpServletRequest();
        SessionAccessFilter.startSession(request, identity);
        var attributes = request.getSession(false);
        S persisted = repository.createSession();
        attributes.getAttributeNames().asIterator().forEachRemaining(name -> persisted.setAttribute(name, attributes.getAttribute(name)));
        repository.save(persisted);
        return "SESSION=" + Base64.getEncoder().encodeToString(persisted.getId().getBytes(StandardCharsets.UTF_8));
    }
}
