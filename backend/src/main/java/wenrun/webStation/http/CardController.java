package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.card.CardDefinition;
import wenrun.webStation.card.PluginCatalogService;
import wenrun.webStation.card.CardService;

@RestController
@RequestMapping("/api/me")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class CardController {
    // 两个最长合法地址可能含 JSON 转义；仅放宽卡片写入，不改变登录等接口的 4 KiB 限制。
    private static final int MAX_CARD_REQUEST_BYTES = 64 * 1024;
    private final CardService cards;
    private final PluginCatalogService plugins;
    private final JsonMapper json;

    /** 绑定内置模板目录、本人卡片服务和 JSON 请求解析。 */
    CardController(CardService cards, PluginCatalogService plugins, JsonMapper json) {
        this.cards = cards;
        this.plugins = plugins;
        this.json = json;
    }

    /** 登录后只返回已上架模板与生效默认值，现有卡片的代码定义由本人数据快照提供。 */
    @GetMapping("/plugins")
    List<CardDefinition> plugins() {
        return plugins.listed();
    }

    /**
     * 用当前会话的工作区检索卡片摘要和修订号，附当前工作区的发布能力。
     * 列表只对本人开放：摘要带内外网地址（数据管理页展示用，访客和其他账号的任何接口都不返回），并附全工作区的摆放计数
     * （不受 type、q 筛选影响）。地址可能含私有服务入口，响应须保持 no-store，不能进入公共缓存。
     */
    @GetMapping("/cards")
    CardService.Page search(@AuthenticationPrincipal SessionIdentity identity, @RequestParam(required = false) String type,
                            @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "1") int page) {
        return cards.search(identity, type == null || type.isBlank() ? null : type, q, page);
    }

    /** 仅本人可以读取单卡配置和同一快照的修订号，用于编辑回填。 */
    @GetMapping("/cards/{id}")
    CardService.CardSnapshot card(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String id) {
        return cards.read(identity, id);
    }

    /** 用锁定的上架模板创建未放置卡片，一律私有；不提供创建即公开，外观定制按平台白名单校验。 */
    @PostMapping(value = "/cards", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<CardService.CardSnapshot> create(@AuthenticationPrincipal SessionIdentity identity,
                                                    HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, MAX_CARD_REQUEST_BYTES, "baseRevision", "type", "title", "style", "config", "appearance");
        var snapshot = cards.create(identity, baseRevision(body), new CardService.Create(JsonRequest.requiredText(body, "type"),
                JsonRequest.requiredText(body, "title"), optionalText(body, "style"), body.get("config"), body.get("appearance")));
        return ResponseEntity.status(HttpStatus.CREATED).body(snapshot);
    }

    /** 按当前会话和修订号修改本人卡片；不接受客户端改类型或归属，只在发布权限通过时改公开状态。 */
    @PatchMapping(value = "/cards/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    CardService.CardSnapshot update(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String id,
                                    HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, MAX_CARD_REQUEST_BYTES, "baseRevision", "title", "style", "config", "isPublic", "appearance");
        if (body.size() < 2) throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请提供需要修改的卡片字段。");
        return cards.update(identity, id, baseRevision(body), new CardService.Edit(optionalText(body, "title"),
                optionalText(body, "style"), body.get("config"), JsonRequest.optionalBoolean(body, "isPublic"), body.get("appearance")));
    }

    /** 按工作区修订号删除本人卡片资料并推进修订号；成功返回无正文的 204。 */
    @DeleteMapping("/cards/{id}")
    ResponseEntity<Void> delete(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String id,
                                @RequestParam long baseRevision) {
        cards.delete(identity, id, checkedRevision(baseRevision));
        return ResponseEntity.noContent().build();
    }

    /** 可选文本被省略时交给服务端取默认值或保留原值，显式 null 不视作有效文本。 */
    private static String optionalText(JsonNode body, String name) {
        return body.has(name) ? JsonRequest.requiredText(body, name) : null;
    }

    /** 拒绝浮点、字符串和溢出的修订号，防止隐式类型转换改变乐观锁条件。 */
    private static long baseRevision(JsonNode body) {
        JsonNode value = body.path("baseRevision");
        if (!value.isIntegralNumber() || !value.canConvertToLong()) throw invalidRevision();
        return checkedRevision(value.longValue());
    }

    /** 增删改必须基于非负工作区修订号。 */
    private static long checkedRevision(long revision) {
        if (revision < 0) throw invalidRevision();
        return revision;
    }

    /** 缺少有效修订号时保持统一的 400 错误。 */
    private static RequestFailure invalidRevision() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请提供有效的工作区修订号。");
    }
}
