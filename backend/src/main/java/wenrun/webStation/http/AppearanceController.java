package wenrun.webStation.http;

import static wenrun.webStation.appearance.AppearanceModels.*;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.appearance.AppearanceService;
import wenrun.webStation.media.MediaAssetService;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AppearanceController {
    private final AppearanceService appearance;
    private final JsonMapper json;

    /** 绑定站点外观服务，读写范围均由当前会话解析。 */
    AppearanceController(AppearanceService appearance, JsonMapper json) {
        this.appearance = appearance;
        this.json = json;
    }

    /** 读取当前账号可编辑的外观快照，管理员读取站点默认，其余账号读取本人覆盖。 */
    @GetMapping({"/api/me/appearance", "/api/admin/appearance"})
    Editor read(@AuthenticationPrincipal SessionIdentity identity) { return appearance.editor(identity); }

    /** 普通账号保存个人覆盖；空字段恢复继承，不修改站点默认。 */
    @PutMapping(value = "/api/me/appearance", consumes = MediaType.APPLICATION_JSON_VALUE)
    Editor savePersonal(@AuthenticationPrincipal SessionIdentity identity, HttpServletRequest request) throws IOException {
        return appearance.save(identity, decode(request), false);
    }

    /** 管理员保存站点默认，显式按外观修订号校验；不接受指定账号或其他工作区。 */
    @PutMapping(value = "/api/admin/appearance", consumes = MediaType.APPLICATION_JSON_VALUE)
    Editor saveDefault(@AuthenticationPrincipal SessionIdentity identity, HttpServletRequest request) throws IOException {
        return appearance.save(identity, decode(request), true);
    }

    private Edit decode(HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, 12 * 1024, "baseRevision", "config");
        var config = JsonRequest.onlyFields(body.path("config"), "name", "logoAssetId", "icp", "police", "visibility",
                "mode", "intervalSeconds", "fixedAssetId", "imageIds");
        Integer interval = config.hasNonNull("intervalSeconds") ? JsonRequest.requiredInt(config, "intervalSeconds") : null;
        return new Edit(JsonRequest.requiredRevision(body), new Config(JsonRequest.nullableText(config, "name"),
                JsonRequest.nullableText(config, "logoAssetId"), filing(config.path("icp")), filing(config.path("police")),
                visibility(config.path("visibility")), JsonRequest.nullableText(config, "mode"), interval,
                JsonRequest.nullableText(config, "fixedAssetId"), images(config.path("imageIds"))));
    }

    private static Filing filing(JsonNode value) {
        if (value.isMissingNode() || value.isNull()) return null;
        JsonRequest.onlyFields(value, "label", "url");
        return new Filing(JsonRequest.nullableText(value, "label"), JsonRequest.nullableText(value, "url"));
    }

    private static Visibility visibility(JsonNode value) {
        if (value.isMissingNode() || value.isNull()) return null;
        JsonRequest.onlyFields(value, "logo", "name", "filings");
        return new Visibility(flag(value, "logo"), flag(value, "name"), flag(value, "filings"));
    }

    private static Boolean flag(JsonNode node, String key) { return node.hasNonNull(key) ? JsonRequest.optionalBoolean(node, key) : null; }

    private static List<String> images(JsonNode list) {
        if (!list.isArray() || list.size() > MediaAssetService.GALLERY_LIMIT) throw JsonRequest.invalidRequest();
        var ids = new ArrayList<String>();
        for (var id : list) {
            if (!id.isString()) throw JsonRequest.invalidRequest();
            ids.add(id.stringValue());
        }
        return ids;
    }
}
