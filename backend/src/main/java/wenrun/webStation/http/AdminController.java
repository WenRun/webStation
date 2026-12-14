package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.admin.AdminMapper.AuditEntry;
import wenrun.webStation.admin.AdminService;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AdminController {
    private final AdminService admin;
    private final JsonMapper json;

    /** 绑定管理员业务服务和请求解析器。 */
    AdminController(AdminService admin, JsonMapper json) {
        this.admin = admin;
        this.json = json;
    }

    /** 仅管理员读取注册开关和内网入口，访客只能读取公开的注册可用状态。 */
    @GetMapping("/api/admin/site")
    AdminService.SiteSettings siteSettings() {
        return admin.siteSettings();
    }

    /** 管理员部分更新站点配置；未提交的字段不变，两项变更与审计一起提交。 */
    @PatchMapping(value = "/api/admin/site", consumes = MediaType.APPLICATION_JSON_VALUE)
    AdminService.SiteSettings updateSite(@AuthenticationPrincipal SessionIdentity identity, HttpServletRequest request,
                                        @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId) throws IOException {
        var body = JsonRequest.read(request, json, "registrationOpen", "lanOrigins");
        Boolean registrationOpen = null;
        if (body.has("registrationOpen")) {
            var open = body.path("registrationOpen");
            if (!open.isBoolean()) throw invalidSettings();
            registrationOpen = open.asBoolean();
        }
        List<String> lanOrigins = null;
        if (body.has("lanOrigins")) {
            var input = body.path("lanOrigins");
            if (!input.isArray()) throw invalidSettings();
            lanOrigins = new ArrayList<>();
            for (var origin : input) {
                if (!origin.isString()) throw invalidSettings();
                lanOrigins.add(origin.stringValue());
            }
        }
        return admin.updateSite(identity, requestId, registrationOpen, lanOrigins);
    }

    /**
     * 为管理员分页搜索账号，只返回管理所需字段，不读取私人资料。
     * 响应另带 lastActiveAdminId（唯一启用中管理员的 id，没有或不止一个时为 null），仅用于界面提示，不影响停用校验。
     */
    @GetMapping("/api/admin/users")
    AdminService.UsersPage users(@RequestParam(defaultValue = "") String q,
                                  @RequestParam(defaultValue = "1") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        return admin.users(q, page, size);
    }

    /** 管理员启停目标账号；保护最后一个有效管理员，状态变化会撤销旧会话。 */
    @PutMapping(value = "/api/admin/users/{id}/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> updateUserStatus(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String id,
                                          HttpServletRequest request,
                                          @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId) throws IOException {
        var body = JsonRequest.read(request, json, "status");
        admin.updateUserStatus(identity, requestId, id, JsonRequest.requiredText(body, "status"));
        return ResponseEntity.noContent().build();
    }

    /** 管理员撤销目标账号旧会话，不改账号状态、口令或工作区。 */
    @PostMapping("/api/admin/users/{id}/revoke-sessions")
    ResponseEntity<Void> revoke(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String id,
                                @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId) {
        admin.revokeSessions(identity, requestId, id);
        return ResponseEntity.noContent().build();
    }

    /** 为管理员分页展示操作审计，不包含请求原文或会话凭据。 */
    @GetMapping("/api/admin/audit")
    AdminService.Page<AuditEntry> audit(@RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return admin.auditEntries(page, size);
    }

    /** 返回固定的格式错误，不回显原始配置。 */
    private RequestFailure invalidSettings() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "站点设置格式不正确。");
    }
}
