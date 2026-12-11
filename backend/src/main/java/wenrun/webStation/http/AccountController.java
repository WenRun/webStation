package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import wenrun.webStation.account.AccountLifecycleService;
import wenrun.webStation.account.AccountProfileService;
import wenrun.webStation.account.SessionIdentity;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AccountController {
    private final AccountProfileService profiles;
    private final AccountLifecycleService accounts;
    private final JsonMapper json;

    AccountController(AccountProfileService profiles, AccountLifecycleService accounts, JsonMapper json) {
        this.profiles = profiles;
        this.accounts = accounts;
        this.json = json;
    }

    @GetMapping("/api/me/profile")
    AccountProfileService.Profile profile(@AuthenticationPrincipal SessionIdentity identity) {
        return profiles.profile(identity);
    }

    @PatchMapping(value = "/api/me/profile", consumes = MediaType.APPLICATION_JSON_VALUE)
    AccountProfileService.Profile updateProfile(@AuthenticationPrincipal SessionIdentity identity,
                                                 HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "email", "phone");
        // 缺省字段不变，显式 null 或空白文本清空。
        return profiles.update(identity, new AccountProfileService.Edit(body.has("email"), JsonRequest.nullableText(body, "email"),
                body.has("phone"), JsonRequest.nullableText(body, "phone")));
    }

    @PostMapping(value = "/api/me/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> changePassword(@AuthenticationPrincipal SessionIdentity identity,
                                        HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "currentPassword", "newPassword", "confirmPassword");
        var renewed = accounts.changePassword(identity, JsonRequest.requiredText(body, "currentPassword"),
                JsonRequest.requiredText(body, "newPassword"), JsonRequest.requiredText(body, "confirmPassword"));
        // 当前浏览器获得新会话；其他设备仍持有旧代数，下一次请求便失效。
        SessionAccessFilter.startSession(request, renewed);
        return ResponseEntity.noContent().build();
    }
}
