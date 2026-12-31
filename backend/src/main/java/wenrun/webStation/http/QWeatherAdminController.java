package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.admin.AdminService;
import wenrun.webStation.weather.QWeatherSettings;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class QWeatherAdminController {
    private final QWeatherSettings settings;
    private final AdminService admin;
    private final JsonMapper json;

    QWeatherAdminController(QWeatherSettings settings, AdminService admin, JsonMapper json) {
        this.settings = settings;
        this.admin = admin;
        this.json = json;
    }

    /** 管理员读取和风配置，密钥只返回是否已设置。 */
    @GetMapping("/api/admin/weather")
    QWeatherSettings.View read() { return settings.view(); }

    /** 管理员保存配置并写入审计；空密钥沿用原值。 */
    @PatchMapping(value = "/api/admin/weather", consumes = MediaType.APPLICATION_JSON_VALUE)
    QWeatherSettings.View update(@AuthenticationPrincipal SessionIdentity actor, HttpServletRequest request,
                                  @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId) throws IOException {
        var input = JsonRequest.read(request, json, "enabled", "host", "key", "perMinute");
        return admin.updateWeather(actor, requestId, input);
    }
}
