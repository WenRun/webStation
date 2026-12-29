package wenrun.webStation.card;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.http.RequestFailure;

/** 数据管理和画布原子保存复用同一套插件校验、规范化和实例限额。 */
@Component
public class CardRules {
    public static final int MAX_CARDS = 1_000;
    private static final int MAX_DATA_BYTES = 2 * 1024 * 1024;
    private static final int MAX_TITLE_LENGTH = 64;

    private final CardPluginRegistry plugins;
    private final JsonMapper json;

    public CardRules(CardPluginRegistry plugins, JsonMapper json) {
        this.plugins = plugins;
        this.json = json;
    }

    public CardDefinition definition(String type) {
        return plugins.require(type).definition();
    }

    public CardRow prepareNew(String workspaceId, CardService.Create input, String effectiveDefaultStyle) {
        CardPlugin plugin = plugins.require(input.type());
        CardDefinition definition = plugin.definition();
        // 新建一律私有；外观定制由平台级白名单校验，与插件业务配置分开。
        var card = new CardService.Card(UUID.randomUUID().toString(), definition.type(), definition.configVersion(),
                title(input.title()), style(definition, input.style() == null ? effectiveDefaultStyle : input.style()),
                false, plugin.normalize(input.config()), CardAppearance.normalize(input.appearance()));
        return row(workspaceId, card);
    }

    public CardRow prepareEdit(CardRow existing, CardService.Edit input) {
        CardService.Card before = existing.toCard();
        // 即使插件类型或旧配置已经不可编辑，也要能单独撤回授权，不重新解释私人资料。
        if (Boolean.FALSE.equals(input.isPublic()) && input.title() == null && input.style() == null
                && input.config() == null && input.appearance() == null) {
            return before.isPublic() ? new CardRow(existing.getWorkspaceId(), privateVersion(before), existing.getDataBytes()) : existing;
        }
        CardPlugin plugin = plugins.require(before.type());
        CardDefinition definition = plugin.definition();
        if (before.configVersion() != definition.configVersion()) {
            throw new RequestFailure(HttpStatus.CONFLICT, "UNSUPPORTED_CARD_CONFIG_VERSION", "当前版本不能编辑这张卡片。");
        }
        // 配置与外观都是整体替换，省略键即可清除；类型和归属不随资料编辑变化，未提交公开许可则保持原值。
        var card = new CardService.Card(before.id(), before.type(), before.configVersion(),
                input.title() == null ? before.title() : title(input.title()),
                input.style() == null ? before.style() : style(definition, input.style()),
                input.isPublic() == null ? before.isPublic() : input.isPublic(),
                input.config() == null ? before.config() : plugin.normalize(input.config()),
                input.appearance() == null ? before.appearance() : CardAppearance.normalize(input.appearance()));
        return card.equals(before) ? existing : row(existing.getWorkspaceId(), card);
    }

    public void checkQuota(long count, long dataBytes) {
        if (count > MAX_CARDS) {
            throw new RequestFailure(HttpStatus.CONFLICT, "CARD_COUNT_LIMIT", "每个工作区最多保存 1000 张卡片。");
        }
        if (dataBytes > MAX_DATA_BYTES) {
            throw new RequestFailure(HttpStatus.CONFLICT, "CARD_DATA_LIMIT", "卡片资料超出工作区 2 MiB 限额，请清理一些资料后重试。");
        }
    }

    private CardRow row(String workspaceId, CardService.Card card) {
        // 按紧凑 UTF-8 JSON 计量，预留较长的 false；切换公开状态不会占用更多配额或阻止撤回。
        return new CardRow(workspaceId, card, json.writeValueAsBytes(card.isPublic() ? privateVersion(card) : card).length);
    }

    private static CardService.Card privateVersion(CardService.Card card) {
        return new CardService.Card(card.id(), card.type(), card.configVersion(), card.title(), card.style(), false, card.config(),
                card.appearance());
    }

    private static String title(String value) {
        String trimmed = value.strip();
        if (trimmed.isEmpty() || !validText(trimmed)) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_TITLE", "请输入卡片名称，不超过 64 个字符。");
        }
        return trimmed;
    }

    static boolean validText(String value) {
        return value.codePointCount(0, value.length()) <= MAX_TITLE_LENGTH && value.codePoints().noneMatch(
                c -> Character.isISOControl(c) || (c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE));
    }

    private static String style(CardDefinition definition, String value) {
        if (definition.styles().stream().noneMatch(option -> option.id().equals(value))) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_STYLE", "请选择该卡片类型支持的样式。");
        }
        return value;
    }
}
