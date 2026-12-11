package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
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
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AuthController {
    private static final int MAX_LOGIN_BODY_BYTES = 4096;
    private final LoginService login;
    private final AuthRateLimiter limits;
    private final JsonMapper json;

    AuthController(LoginService login, AuthRateLimiter limits, JsonMapper json) {
        this.login = login;
        this.limits = limits;
        this.json = json;
    }

    @GetMapping("/api/auth/csrf")
    CsrfResponse csrf(HttpServletRequest request) {
        limits.checkCsrf(request.getRemoteAddr());
        var exposed = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return new CsrfResponse(exposed.getToken());
    }

    @PostMapping(value = "/api/auth/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> login(HttpServletRequest request) throws IOException {
        JsonNode body = parseCredentials(request);
        // 未配置可信代理时只能使用 TCP 对端地址，不信任客户端转发头。
        SessionIdentity identity = login.authenticate(body.get("username").stringValue(),
                body.get("password").stringValue(), request.getRemoteAddr());
        SessionAccessFilter.startSession(request, identity);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/auth/logout")
    ResponseEntity<Void> logout(HttpServletRequest request) {
        SessionAccessFilter.endSession(request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/me/session")
    SessionIdentity.Viewer session(@AuthenticationPrincipal SessionIdentity identity) {
        return identity.viewer();
    }

    private JsonNode parseCredentials(HttpServletRequest request) throws IOException {
        // 限制读入字节数，包括没有 Content-Length 的请求。
        byte[] bytes = request.getInputStream().readNBytes(MAX_LOGIN_BODY_BYTES + 1);
        if (bytes.length > MAX_LOGIN_BODY_BYTES) {
            throw new RequestFailure(HttpStatus.PAYLOAD_TOO_LARGE, "REQUEST_TOO_LARGE", "登录请求过大。");
        }
        JsonNode root;
        try {
            root = json.readTree(bytes);
        } catch (JacksonException malformed) {
            throw invalidRequest();
        }
        if (root == null || !root.isObject() || root.size() != 2
                || !root.path("username").isString() || !root.path("password").isString()) throw invalidRequest();
        return root;
    }

    private RequestFailure invalidRequest() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "登录请求格式不正确。");
    }

    record CsrfResponse(String token) {}
}
