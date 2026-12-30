package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.admin.AdminService;
import wenrun.webStation.card.CardRules;
import wenrun.webStation.card.CardService;
import wenrun.webStation.layout.LayoutService;
import wenrun.webStation.site.ClientNetwork;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class LayoutController {
    // 单次提交可包含整个工作区，紧凑卡片数据上限 2 MiB；再给坐标和传输开销留出余量。
    private static final int MAX_LAYOUT_REQUEST_BYTES = 4 * 1024 * 1024;
    private final LayoutService layouts;
    private final AdminService admin;
    private final JsonMapper json;
    private final ClientNetwork clientNetwork;

    /** 绑定本人布局服务、管理员发布服务、JSON 解析和访客网络判断，不从 URL 或请求体取得账号或工作区。 */
    LayoutController(LayoutService layouts, JsonMapper json, ClientNetwork clientNetwork, AdminService admin) {
        this.admin = admin;
        this.layouts = layouts;
        this.json = json;
        this.clientNetwork = clientNetwork;
    }

    /** 读取本人布局、外观与已有类型约束（含下架类型），预览时不接受其他用户标识。附带的访客网络只供预览显示状态，不参与校验。 */
    @GetMapping("/api/me/layout")
    LayoutService.Snapshot snapshot(@AuthenticationPrincipal SessionIdentity identity, HttpServletRequest request) {
        return layouts.read(identity, clientNetwork.resolve(request));
    }

    /** 保存本人完整布局；位置、新卡和资料编辑同事务提交，不影响访客页。 */
    @PutMapping(value = "/api/me/layout", consumes = MediaType.APPLICATION_JSON_VALUE)
    LayoutService.Saved save(@AuthenticationPrincipal SessionIdentity identity, HttpServletRequest request) throws IOException {
        return layouts.save(identity, readSave(request));
    }

    /** 仅管理员可取独立访客画布、模板与站点外观，读取不发布、不引用个人资料库。 */
    @GetMapping("/api/admin/guest-layout")
    LayoutService.Snapshot guest(@AuthenticationPrincipal SessionIdentity identity) {
        return layouts.readGuest(identity);
    }

    /** 管理员凭会话和 CSRF 按修订号发布整页。事务内替换访客布局、清理移出卡片并记录审计。 */
    @PutMapping(value = "/api/admin/guest-layout", consumes = MediaType.APPLICATION_JSON_VALUE)
    LayoutService.Saved publish(@AuthenticationPrincipal SessionIdentity identity,
                                @RequestAttribute(RequestMetadataFilter.REQUEST_ID) String requestId,
                                HttpServletRequest request) throws IOException {
        return admin.publishGuest(identity, requestId, readSave(request));
    }

    /** 两类画布共用严格的请求结构；目标工作区由服务端入口决定。 */
    private LayoutService.Save readSave(HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, MAX_LAYOUT_REQUEST_BYTES, "baseRevision", "items", "newCards", "cardUpdates");
        return new LayoutService.Save(JsonRequest.requiredRevision(body),
                readList(body.path("items"), false, LayoutController::item),
                readList(body.path("newCards"), true, LayoutController::newCard),
                readList(body.path("cardUpdates"), true, LayoutController::update));
    }

    /** 只读布局允许的引用和零基整数坐标，拒绝浮点、字符串和越过整数范围的值。 */
    private static LayoutService.Item item(JsonNode row) {
        JsonRequest.onlyFields(row, "cardId", "clientId", "x", "y", "w", "h");
        return new LayoutService.Item(optionalReference(row, "cardId"), optionalReference(row, "clientId"),
                JsonRequest.requiredInt(row, "x"), JsonRequest.requiredInt(row, "y"),
                JsonRequest.requiredInt(row, "w"), JsonRequest.requiredInt(row, "h"));
    }

    /** 解析本次布局内的临时实例；配置版本与最终 ID 由服务端决定，不接受逐卡公开字段。 */
    private static LayoutService.NewCard newCard(JsonNode row) {
        JsonRequest.onlyFields(row, "clientId", "type", "title", "style", "config", "appearance");
        return new LayoutService.NewCard(reference(row, "clientId"),
                new CardService.Create(JsonRequest.requiredText(row, "type"), JsonRequest.requiredText(row, "title"),
                        optionalText(row, "style"), row.get("config"), row.get("appearance")));
    }

    /** 解析已有卡片的可编辑字段；配置与外观整体替换，省略字段则保留原值；旧公开设置由服务层统一拒绝。 */
    private static LayoutService.Update update(JsonNode row) {
        JsonRequest.onlyFields(row, "cardId", "title", "style", "config", "isPublic", "appearance");
        if (row.size() < 2) throw JsonRequest.invalidRequest();
        return new LayoutService.Update(reference(row, "cardId"),
                new CardService.Edit(optionalText(row, "title"), optionalText(row, "style"), row.get("config"),
                        JsonRequest.optionalBoolean(row, "isPublic"), row.get("appearance")));
    }

    /** 限制批量清单的数量，空位置清单表示清空画布，不删除现有卡片。 */
    private static <T> List<T> readList(JsonNode value, boolean optional, Function<JsonNode, T> decode) {
        if (optional && value.isMissingNode()) return List.of();
        if (!value.isArray()) throw JsonRequest.invalidRequest();
        if (value.size() > CardRules.MAX_CARDS) throw LayoutService.tooMany();
        var result = new ArrayList<T>(value.size());
        for (JsonNode entry : value) result.add(decode.apply(entry));
        return result;
    }

    /** 被省略的文本交由服务默认或保留；显式空值不是文本。 */
    private static String optionalText(JsonNode body, String key) {
        return body.has(key) ? JsonRequest.requiredText(body, key) : null;
    }

    /** 区分未提交的引用和错误值，最终要求恰好选择一种引用。 */
    private static String optionalReference(JsonNode body, String key) {
        return body.has(key) ? reference(body, key) : null;
    }

    /** 引用是有界标识，不允许长字符串进入归属查询。 */
    private static String reference(JsonNode body, String key) {
        String value = JsonRequest.requiredText(body, key);
        if (value.isEmpty() || value.length() > 64) throw JsonRequest.invalidRequest();
        return value;
    }
}
