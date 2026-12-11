package wenrun.webStation.http;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import wenrun.webStation.account.AccountLifecycleService;
import wenrun.webStation.account.AuthRateLimiter;
import wenrun.webStation.account.LoginService;
import wenrun.webStation.account.SessionIdentity;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AuthController {
    private final LoginService login;
    private final AccountLifecycleService accounts;
    private final AuthRateLimiter limits;
    private final JsonMapper json;

    AuthController(LoginService login, AccountLifecycleService accounts, AuthRateLimiter limits, JsonMapper json) {
        this.login = login;
        this.accounts = accounts;
        this.limits = limits;
        this.json = json;
    }

    @GetMapping("/api/auth/csrf")
    CsrfResponse csrf(HttpServletRequest request, @AuthenticationPrincipal SessionIdentity identity) {
        limits.checkCsrf(request.getRemoteAddr());
        var exposed = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return new CsrfResponse(exposed.getToken(), identity == null ? null : identity.viewer());
    }

    @PostMapping(value = "/api/auth/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> register(HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "username", "password", "confirmPassword");
        accounts.register(JsonRequest.requiredText(body, "username"), JsonRequest.requiredText(body, "password"),
                JsonRequest.requiredText(body, "confirmPassword"), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PostMapping(value = "/api/auth/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> login(HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "username", "password");
        // 未配置可信代理时只能使用 TCP 对端地址，不信任客户端转发头。
        SessionIdentity identity = login.authenticate(JsonRequest.requiredText(body, "username"),
                JsonRequest.requiredText(body, "password"), request.getRemoteAddr());
        SessionAccessFilter.startSession(request, identity);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/auth/logout")
    ResponseEntity<Void> logout(HttpServletRequest request) {
        SessionAccessFilter.endSession(request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/me/session")
    SessionIdentity.SessionView session(@AuthenticationPrincipal SessionIdentity identity) {
        return identity.sessionView();
    }

    // 前端保存私有编辑时，用同一会话签发的令牌与展示身份防止跨标签换号串写。
    record CsrfResponse(String token, @JsonInclude(JsonInclude.Include.NON_NULL) SessionIdentity.Viewer viewer) {}
}
