package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.admin.AdminMapper.AuditEntry;
import wenrun.webStation.admin.AdminService;
import wenrun.webStation.media.storage.MediaStorageService;
import java.io.IOException;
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
import tools.jackson.databind.JsonNode;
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

    /** 仅管理员读取注册开关与图床配置（密钥脱敏为 xxxSet），访客只能读取公开的注册可用状态。 */
    @GetMapping("/api/admin/site")
    AdminService.SiteSettings siteSettings() {
        return admin.siteSettings();
    }

    /**
     * 管理员更新注册开关与图床配置，与审计一起提交。请求体只接受这两个字段，
     * mediaStorage 是整对象替换语义：密钥留空表示沿用已存值，多余字段一律拒绝且错误文案固定不回显原文。
     */
    @PatchMapping(value = "/api/admin/site", consumes = MediaType.APPLICATION_JSON_VALUE)
    AdminService.SiteSettings updateSite(@AuthenticationPrincipal SessionIdentity identity, HttpServletRequest request,
                                        @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId) throws IOException {
        var body = JsonRequest.read(request, json, "registrationOpen", "mediaStorage");
        Boolean registrationOpen = null;
        if (body.has("registrationOpen")) {
            var open = body.path("registrationOpen");
            if (!open.isBoolean()) throw invalidSettings();
            registrationOpen = open.asBoolean();
        }
        JsonNode mediaStorage = null;
        if (body.has("mediaStorage")) {
            mediaStorage = body.path("mediaStorage");
            if (!mediaStorage.isObject()) throw invalidSettings();
        }
        return admin.updateSite(identity, requestId, registrationOpen, mediaStorage);
    }

    /**
     * 管理员对提交前的图床配置做连通性探测（put→get→delete 回环），用于保存前排错；
     * 只验证连接不落库不审计，探测对象使用随机键并及时删除。
     */
    @PostMapping(value = "/api/admin/media-storage/test", consumes = MediaType.APPLICATION_JSON_VALUE)
    MediaStorageService.Probe testMediaStorage(@AuthenticationPrincipal SessionIdentity identity, HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "mediaStorage");
        var mediaStorage = body.path("mediaStorage");
        if (!mediaStorage.isObject()) throw invalidSettings();
        return admin.probeMediaStorage(mediaStorage);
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
