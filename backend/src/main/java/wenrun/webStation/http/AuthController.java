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

    /** 绑定认证、账号生命周期和限流依赖。 */
    AuthController(LoginService login, AccountLifecycleService accounts, AuthRateLimiter limits, JsonMapper json) {
        this.login = login;
        this.accounts = accounts;
        this.limits = limits;
        this.json = json;
    }

    /** 在限流检查后签发当前会话的 CSRF 令牌；登录用户只附用于确认提交身份的用户名。 */
    @GetMapping("/api/auth/csrf")
    CsrfResponse csrf(HttpServletRequest request, @AuthenticationPrincipal SessionIdentity identity) {
        limits.checkCsrf(request.getRemoteAddr());
        var exposed = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return new CsrfResponse(exposed.getToken(), identity == null ? null : new CsrfViewer(identity.username()));
    }

    /** 注册开关开启时创建普通账号和工作区，成功返回 201，不自动登录。 */
    @PostMapping(value = "/api/auth/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ApiResponse<Void>> register(HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "username", "password", "confirmPassword");
        accounts.register(JsonRequest.requiredText(body, "username"), JsonRequest.requiredText(body, "password"),
                JsonRequest.requiredText(body, "confirmPassword"), request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(null, RequestMetadataFilter.requestId(request)));
    }

    /** 核验凭据后销毁旧会话并签发新会话，不在响应正文中返回凭据。 */
    @PostMapping(value = "/api/auth/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> login(HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "username", "password");
        // 未配置可信代理时只能使用 TCP 对端地址，不信任客户端转发头。
        SessionIdentity identity = login.authenticate(JsonRequest.requiredText(body, "username"),
                JsonRequest.requiredText(body, "password"), request.getRemoteAddr());
        SessionAccessFilter.startSession(request, identity);
        return ResponseEntity.noContent().build();
    }

    /** 经 CSRF 校验后销毁当前会话，返回 204。 */
    @PostMapping("/api/auth/logout")
    ResponseEntity<Void> logout(HttpServletRequest request) {
        SessionAccessFilter.endSession(request);
        return ResponseEntity.noContent().build();
    }

    /** 返回本人和头像及管理入口资格，不替代后台或图片读取的逐次授权。 */
    @GetMapping("/api/me/session")
    SessionIdentity.SessionView session(@AuthenticationPrincipal SessionIdentity identity) {
        return identity.sessionView();
    }

    // 前端保存私有编辑时，用同一会话签发的令牌与展示身份防止跨标签换号串写。
    record CsrfResponse(String token, @JsonInclude(JsonInclude.Include.NON_NULL) CsrfViewer viewer) {}
    record CsrfViewer(String username) {}
}
