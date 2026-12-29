package wenrun.webStation.transfer;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.card.CardPluginRegistry;
import wenrun.webStation.card.CardRow;
import wenrun.webStation.card.CardRules;
import wenrun.webStation.card.CardService;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.layout.GridPosition;
import wenrun.webStation.layout.GridRules;
import wenrun.webStation.layout.LayoutMapper;
import wenrun.webStation.media.MediaAssetService;

@Component
public class WorkspaceBackupCodec {
    static final int MAX_FILE_BYTES = 16 * 1024 * 1024;
    static final String FORMAT = "webstation-workspace";
    static final int VERSION = 1;
    static final String PNG = "image/png";
    private static final int MAX_ICON_INPUT_BYTES = 256 * 1024;
    private static final int MAX_ICON_BASE64 = ((MAX_ICON_INPUT_BYTES + 2) / 3) * 4;
    private static final Pattern REF = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
    private static final JsonMapper READER = JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxDocumentLength(MAX_FILE_BYTES).maxTokenCount(60_000)
                    .maxNestingDepth(24).maxNameLength(64).maxStringLength(MAX_ICON_BASE64).maxNumberLength(20).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final JsonMapper json;
    private final CardPluginRegistry plugins;
    private final CardRules rules;
    private final MediaAssetService media;

    public WorkspaceBackupCodec(JsonMapper json, CardPluginRegistry plugins, CardRules rules, MediaAssetService media) {
        this.json = json;
        this.plugins = plugins;
        this.rules = rules;
        this.media = media;
    }

    static byte[] receive(long length, InputStream input) {
        if (length > MAX_FILE_BYTES) throw oversized();
        try {
            byte[] bytes = input.readNBytes(MAX_FILE_BYTES + 1);
            if (bytes.length > MAX_FILE_BYTES) throw oversized();
            return bytes;
        } catch (IOException failure) {
            throw invalidJson();
        }
    }

    byte[] write(WorkspaceArchive archive) {
        byte[] bytes = json.writeValueAsBytes(archive);
        if (bytes.length > MAX_FILE_BYTES) throw oversized();
        return bytes;
    }

    Prepared verify(byte[] bytes, String workspaceId) {
        JsonNode root;
        try { root = READER.readTree(bytes); }
        catch (JacksonException malformed) { throw invalidJson(); }
        if (root == null || root.isMissingNode()) throw invalidJson();
        if (!root.isObject() || !FORMAT.equals(root.path("format").stringValue(null))
                || !canonicalNumber(root.path("formatVersion"), VERSION) || !canonicalNumber(root.path("columns"), GridRules.COLUMNS)) {
            throw new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "BACKUP_UNSUPPORTED_FORMAT", "只接受正式 24 列、版本 1 的个人配置 JSON。");
        }
        fields(root, "format", "formatVersion", "columns", "cards", "layout", "assets");
        var items = array(root.path("cards"), CardRules.MAX_CARDS);
        var positions = array(root.path("layout"), CardRules.MAX_CARDS);
        var originalAssets = root.has("assets") ? array(root.path("assets"), MediaAssetService.CARD_ICON_COUNT) : null;
        var knownCards = new LinkedHashMap<String, RestorableCard>();
        var normalizedCards = new ArrayList<WorkspaceArchive.Card>();
        var wantedIcons = new HashSet<String>();
        for (var item : items) {
            fields(item, "ref", "type", "configVersion", "title", "style", "config", "appearance", "iconRef");
            String ref = reference(item.path("ref"));
            String type = string(item.path("type"));
            var plugin = plugins.find(type).orElseThrow(WorkspaceBackupCodec::unsupportedPlugin);
            var definition = plugin.definition();
            if (!canonicalNumber(item.path("configVersion"), definition.configVersion())) throw unsupportedPlugin();
            if (knownCards.containsKey(ref)) throw invalid("备份中的卡片标识重复。");
            String iconRef = item.has("iconRef") ? reference(item.path("iconRef")) : null;
            if (iconRef != null) wantedIcons.add(iconRef);
            // 恢复与新增入口分离：已编译的下架类型仍可恢复，实例一律重新分配 ID、标为私有；
            // 外观定制随卡片恢复，仍按平台白名单重新校验。
            var row = rules.prepareNew(workspaceId, new CardService.Create(type, string(item.path("title")),
                    string(item.path("style")), item.get("config"), item.get("appearance")), definition.defaultStyle());
            knownCards.put(ref, new RestorableCard(row, iconRef));
            normalizedCards.add(new WorkspaceArchive.Card(ref, type, definition.configVersion(), row.getTitle(), row.getStyle(),
                    row.getConfig(), row.getAppearance(), iconRef));
        }
        long cardBytes = knownCards.values().stream().mapToLong(card -> card.row().getDataBytes()).sum();
        rules.checkQuota(knownCards.size(), cardBytes);
        var grid = new GridRules();
        var placedRefs = new HashSet<String>();
        var normalizedLayout = new ArrayList<WorkspaceArchive.Position>();
        var restorePositions = new ArrayList<LayoutMapper.PositionRow>();
        for (var item : positions) {
            fields(item, "cardRef", "x", "y", "w", "h");
            String ref = reference(item.path("cardRef"));
            var saved = knownCards.get(ref);
            if (saved == null || !placedRefs.add(ref)) throw invalid("网格引用了不存在或重复放置的卡片。");
            int x = integer(item, "x"), y = integer(item, "y"), w = integer(item, "w"), h = integer(item, "h");
            var position = new GridPosition(saved.row().getId(), x, y, w, h);
            grid.place(position, rules.definition(saved.row().getType()).minSize());
            restorePositions.add(new LayoutMapper.PositionRow(UUID.randomUUID().toString(), position));
            normalizedLayout.add(new WorkspaceArchive.Position(ref, x, y, w, h));
        }
        var icons = new LinkedHashMap<String, MediaAssetService.BackupIcon>();
        var normalizedAssets = new ArrayList<WorkspaceArchive.Asset>();
        long totalIcons = 0;
        if (originalAssets != null) for (var item : originalAssets) {
            fields(item, "ref", "contentType", "data");
            String ref = reference(item.path("ref"));
            if (!wantedIcons.contains(ref) || icons.containsKey(ref)) throw invalid("图标标识重复或没有对应卡片引用。");
            if (!PNG.equals(item.path("contentType").stringValue(null))) throw invalidIcon();
            var icon = icon(string(item.path("data")));
            totalIcons += icon.bytes().length;
            if (totalIcons > MediaAssetService.CARD_ICON_BYTES) throw invalid("备份图标合计不得超过 1 MiB。");
            icons.put(ref, icon);
            normalizedAssets.add(new WorkspaceArchive.Asset(ref, PNG, Base64.getEncoder().encodeToString(icon.bytes())));
        }
        if (!icons.keySet().equals(wantedIcons)) throw invalid("有卡片引用了缺失的图标。");
        return new Prepared(new WorkspaceArchive(FORMAT, VERSION, GridRules.COLUMNS, normalizedCards, normalizedLayout, normalizedAssets),
                List.copyOf(knownCards.values()), List.copyOf(restorePositions), icons, cardBytes);
    }

    private MediaAssetService.BackupIcon icon(String data) {
        if (data.length() > MAX_ICON_BASE64) throw invalidIcon();
        try {
            byte[] decoded = Base64.getDecoder().decode(data);
            if (decoded.length > MAX_ICON_INPUT_BYTES) throw invalidIcon();
            return media.normalizeBackupIcon(decoded);
        } catch (IllegalArgumentException malformed) {
            throw invalidIcon();
        } catch (RequestFailure failure) {
            if (failure.status().is4xxClientError() && failure.status() != HttpStatus.TOO_MANY_REQUESTS) throw invalidIcon();
            throw failure;
        }
    }

    private static void fields(JsonNode node, String... allowed) {
        if (!node.isObject()) throw invalid("备份的对象结构不正确。");
        int matched = 0;
        for (String key : allowed) if (node.has(key)) matched++;
        if (matched != node.size()) throw invalid("备份包含不允许的字段。");
    }

    private static JsonNode array(JsonNode node, int max) {
        if (!node.isArray() || node.size() > max) throw invalid("卡片、布局或图标列表格式不正确或超限。");
        return node;
    }

    private static String string(JsonNode node) {
        if (!node.isString()) throw invalid("备份缺少必要文本字段或类型不正确。");
        return node.stringValue();
    }

    private static String reference(JsonNode node) {
        String ref = string(node);
        if (!REF.matcher(ref).matches()) throw invalid("文件内引用格式不正确。");
        return ref;
    }

    private static boolean canonicalNumber(JsonNode node, int expected) {
        return node.isIntegralNumber() && node.canConvertToInt() && node.intValue() == expected;
    }

    private static int integer(JsonNode node, String key) {
        var value = node.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) throw invalid("布局坐标和尺寸必须是整数。");
        return value.intValue();
    }

    private static RequestFailure oversized() {
        return new RequestFailure(HttpStatus.PAYLOAD_TOO_LARGE, "BACKUP_TOO_LARGE", "个人备份文件不能超过 16 MiB。");
    }
    private static RequestFailure invalidJson() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "BACKUP_INVALID_JSON", "无法读取 JSON，文件可能损坏、字段重复或结构超限。");
    }
    private static RequestFailure invalid(String message) {
        return new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "BACKUP_INVALID_DOCUMENT", message);
    }
    private static RequestFailure invalidIcon() {
        return new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "BACKUP_INVALID_ICON", "备份图标必须为不超过 256 KiB 的静态 PNG Base64 数据。");
    }
    private static RequestFailure unsupportedPlugin() {
        return new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "BACKUP_UNSUPPORTED_PLUGIN", "备份含应用未安装的组件类型或不支持的配置版本。");
    }

    record RestorableCard(CardRow row, String iconRef) {}
    record Prepared(WorkspaceArchive document, List<RestorableCard> cards, List<LayoutMapper.PositionRow> positions,
                    Map<String, MediaAssetService.BackupIcon> icons, long cardBytes) {}
}
