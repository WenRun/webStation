package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.admin.AdminService;
import wenrun.webStation.card.PluginCatalogService;

@RestController
@RequestMapping("/api/admin/plugins")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class PluginCatalogController {
    private final AdminService admin;
    private final JsonMapper json;

    /** 接入带管理员角色校验和审计的目录维护接口。 */
    PluginCatalogController(AdminService admin, JsonMapper json) { this.admin = admin; this.json = json; }

    /** 仅管理员可查看包括下架项在内的已编译组件目录和当前修订号。 */
    @GetMapping
    List<PluginCatalogService.Entry> list() { return admin.plugins(); }

    /** 管理员按模板标识更新可维护默认值；省略保持原值，显式 null 恢复代码默认，不改变已保存卡片。 */
    @PatchMapping(value = "/{type}", consumes = MediaType.APPLICATION_JSON_VALUE)
    PluginCatalogService.Entry saveDefaults(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String type,
                                             @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId,
                                             HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "baseRevision", "name", "description", "defaultStyle", "defaultWidth", "defaultHeight",
                "sortOrder", "recommended", "defaultConfig", "defaultAppearance");
        if (body.size() <= 1) throw JsonRequest.invalidRequest();
        var patch = new PluginCatalogService.Patch(text(body, "name"), text(body, "description"), text(body, "defaultStyle"),
                number(body, "defaultWidth"), number(body, "defaultHeight"), number(body, "sortOrder"),
                new PluginCatalogService.Field<>(body.has("recommended"), body.hasNonNull("recommended") ? JsonRequest.optionalBoolean(body, "recommended") : null),
                new PluginCatalogService.Field<>(body.has("defaultConfig"), body.get("defaultConfig")),
                new PluginCatalogService.Field<>(body.has("defaultAppearance"), body.get("defaultAppearance")));
        return admin.savePluginDefaults(identity, requestId, type, JsonRequest.requiredRevision(body), patch);
    }

    /** 管理员明确上下架；下架需确认，目录状态和审计原子提交，只影响新增。 */
    @PutMapping(value = "/{type}/listing", consumes = MediaType.APPLICATION_JSON_VALUE)
    PluginCatalogService.Entry saveListing(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String type,
                                            @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId,
                                            HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "baseRevision", "listed", "confirm");
        var listed = JsonRequest.optionalBoolean(body, "listed");
        if (listed == null) throw JsonRequest.invalidRequest();
        boolean confirmed = Boolean.TRUE.equals(JsonRequest.optionalBoolean(body, "confirm"));
        return admin.savePluginListing(identity, requestId, type, JsonRequest.requiredRevision(body), listed, confirmed);
    }

    /** 管理员一次提交多款模板的上架或确认下架。拒绝重复标识，修订检查、写入和逐项审计同事务完成。 */
    @PutMapping(value = "/listing", consumes = MediaType.APPLICATION_JSON_VALUE)
    List<PluginCatalogService.Entry> batchListing(@AuthenticationPrincipal SessionIdentity identity,
            @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId, HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, 16384, "items", "listed", "confirm");
        var items = body.path("items");
        var listed = JsonRequest.optionalBoolean(body, "listed");
        if (listed == null || !items.isArray() || items.isEmpty() || items.size() > 100) throw JsonRequest.invalidRequest();
        var revisions = new java.util.HashMap<String, Long>();
        for (var item : items) {
            JsonRequest.onlyFields(item, "templateId", "baseRevision");
            if (revisions.put(JsonRequest.requiredText(item, "templateId"), JsonRequest.requiredRevision(item)) != null)
                throw JsonRequest.invalidRequest();
        }
        return admin.saveTemplateListings(identity, requestId, revisions, listed, Boolean.TRUE.equals(JsonRequest.optionalBoolean(body, "confirm")));
    }

    /** 区分部分更新的未提交值与显式清除覆盖。 */
    private static PluginCatalogService.Field<String> text(JsonNode body, String key) {
        return new PluginCatalogService.Field<>(body.has(key), JsonRequest.nullableText(body, key));
    }

    /** 默认尺寸仅接受整数或用于恢复代码默认的 null。 */
    private static PluginCatalogService.Field<Integer> number(JsonNode body, String key) {
        return new PluginCatalogService.Field<>(body.has(key), body.hasNonNull(key) ? JsonRequest.requiredInt(body, key) : null);
    }
}
