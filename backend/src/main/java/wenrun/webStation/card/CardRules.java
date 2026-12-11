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

    public CardRow prepareNew(String workspaceId, CardService.Create input) {
        CardPlugin plugin = plugins.require(input.type());
        CardDefinition definition = plugin.definition();
        var card = new CardService.Card(UUID.randomUUID().toString(), definition.type(), definition.configVersion(),
                title(input.title()), input.style() == null ? definition.defaultStyle() : style(definition, input.style()),
                false, plugin.normalize(input.config()));
        return row(workspaceId, card);
    }

    public CardRow prepareEdit(CardRow existing, CardService.Edit input) {
        CardService.Card before = existing.toCard();
        CardPlugin plugin = plugins.require(before.type());
        CardDefinition definition = plugin.definition();
        if (before.configVersion() != definition.configVersion()) {
            throw new RequestFailure(HttpStatus.CONFLICT, "UNSUPPORTED_CARD_CONFIG_VERSION", "当前版本不能编辑这张卡片。");
        }
        // 配置整体替换，省略某个地址即可清除；类型、归属和公开许可不随资料编辑变化。
        var card = new CardService.Card(before.id(), before.type(), before.configVersion(),
                input.title() == null ? before.title() : title(input.title()),
                input.style() == null ? before.style() : style(definition, input.style()), before.isPublic(),
                input.config() == null ? before.config() : plugin.normalize(input.config()));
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
        // 只按规范化后的紧凑 UTF-8 JSON 计量，不依赖 MySQL 输出格式。
        return new CardRow(workspaceId, card, json.writeValueAsBytes(card).length);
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
