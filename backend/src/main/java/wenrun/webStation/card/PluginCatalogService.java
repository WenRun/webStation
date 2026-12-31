package wenrun.webStation.card;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.layout.GridRules;

@Service
public class PluginCatalogService {
    private final CardPluginRegistry registry;
    private final PluginCatalogMapper catalog;

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Map<String, CardDefinition> templates = new LinkedHashMap<>();

    public PluginCatalogService(CardPluginRegistry registry, PluginCatalogMapper catalog) {
        this.registry = registry;
        this.catalog = catalog;
        // 分类由插件提供。只有声明独立尺寸的款式才有自己的目录行，链接配色仍是一个模板。
        for (var base : registry.definitions()) {
            if (!base.split()) {
                register(base.type(), base);
                continue;
            }
            for (var style : base.styles()) {
                var variant = new CardDefinition(base.type(), base.releaseVersion(), base.configVersion(), style.label(),
                        style.description(), base.icon(), List.of(style), style.id(), style.defaultSize(), style.minSize());
                register(base.templateId(style.id()), variant);
            }
        }
    }

    private void register(String key, CardDefinition template) {
        if (key.length() > 32 || templates.putIfAbsent(key, template) != null)
            throw new IllegalStateException("内置模板标识重复或超长：" + key);
    }

    public List<Template> listed() {
        return adminList().stream().filter(Entry::listed).map(Entry::template).toList();
    }

    public List<Entry> adminList() {
        var rows = catalog.list().stream().collect(Collectors.toMap(PluginCatalogMapper.Row::type, Function.identity()));
        return templates.entrySet().stream().map(item -> entry(item.getValue(), requireRow(rows.get(item.getKey()))))
                .sorted(Comparator.comparing((Entry e) -> e.template().type())
                        .thenComparing(e -> !e.template().recommended()).thenComparingInt(e -> e.template().sortOrder()))
                .toList();
    }

    public List<CardDefinition> installedFor(Collection<String> types) {
        var used = Set.copyOf(types);
        return registry.definitions().stream().filter(type -> used.contains(type.type())).toList();
    }

    public String auditType(String id) {
        return templates.containsKey(id) ? id : null;
    }

    private CardDefinition requireTemplate(String id) {
        var base = templates.get(id);
        if (base == null) throw new RequestFailure(HttpStatus.BAD_REQUEST, "UNSUPPORTED_CARD_TYPE", "不支持所选卡片模板。");
        return base;
    }

    private String creationKey(CardService.Create input) {
        var base = registry.require(input.type()).definition();
        var key = base.templateId(input.style());
        if (!templates.containsKey(key)) throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_STYLE", "不支持所选款式。");
        return key;
    }

    /** 账号锁后、工作区锁前按固定顺序取得共享锁。更新请求只有实例 ID 和目标款式，
     * 先锁定匹配的候选，再按工作区归属及原款式决定是否需要检查上架状态。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Selection lockForWrite(Collection<CardService.Create> creates, Collection<String> styles) {
        var keys = new TreeSet<String>();
        creates.forEach(input -> keys.add(creationKey(input)));
        if (!styles.isEmpty()) templates.forEach((key, base) -> {
            if (base.split() && styles.contains(base.defaultStyle())) keys.add(key);
        });
        var locked = new LinkedHashMap<String, Entry>();
        for (String key : keys) locked.put(key, entry(templates.get(key), requireRow(catalog.lockShared(key))));
        var selection = new Selection(locked);
        creates.forEach(input -> selection.requireListed(creationKey(input)));
        return selection;
    }

    public final class Selection {
        private final Map<String, Entry> entries;
        private Selection(Map<String, Entry> entries) { this.entries = entries; }

        private Template requireListed(String key) {
            var entry = entries.get(key);
            if (entry == null || !entry.listed()) throw new RequestFailure(HttpStatus.CONFLICT, "PLUGIN_NOT_LISTED",
                    "此款式已下架，不能新建或切换到该款式。已有卡片不受影响。");
            return entry.template();
        }

        public CardService.Create defaults(CardService.Create input) {
            var template = requireListed(creationKey(input));
            // 外观整体替换，显式空对象表示用户已恢复平台样式。业务设置只补缺失字段。
            var config = input.config();
            if (template.defaultConfig() instanceof ObjectNode defaults && config instanceof ObjectNode supplied) {
                var merged = JSON.createObjectNode();
                merged.setAll(defaults);
                merged.setAll(supplied);
                config = merged;
            }
            return new CardService.Create(input.type(), input.title(), Objects.requireNonNullElse(input.style(), template.defaultStyle()),
                    config, input.appearance() == null ? template.defaultAppearance() : input.appearance());
        }

        public void checkSwitch(CardRow before, CardRow after) {
            var base = registry.require(before.getType()).definition();
            if (base.split() && !before.getStyle().equals(after.getStyle())) requireListed(base.templateId(after.getStyle()));
        }
    }

    /** 仅由管理员审计事务调用：同一行的修改、锁以及审计必须一起提交。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Entry changeDefaults(String type, long revision, Patch patch) {
        var base = requireTemplate(type);
        var current = checkRevision(catalog.lockExclusive(type), revision);
        var name = trim(patch.name().or(current.nameOverride()), 64, false);
        var description = trim(patch.description().or(current.descriptionOverride()), 200, true);
        var style = patch.defaultStyle().or(current.defaultStyle());
        if (patch.defaultStyle().supplied() && style != null && !supports(base, style)) {
            throw invalid("此组件不支持所选样式。");
        }
        var width = patch.defaultWidth().supplied() ? checkSize(patch.defaultWidth().value(), base.minSize().w(), GridRules.COLUMNS) : current.defaultWidth();
        var height = patch.defaultHeight().supplied() ? checkSize(patch.defaultHeight().value(), base.minSize().h(), GridRules.MAX_ROWS) : current.defaultHeight();
        var order = patch.sortOrder().or(current.sortOrder());
        if (order != null && (order < 0 || order > 9999)) throw invalid("排序值须在 0 到 9999 之间。");
        var config = patch.defaultConfig().supplied() ? encode(validateConfig(base, patch.defaultConfig().value())) : current.defaultConfig();
        var appearance = patch.defaultAppearance().supplied() ? encode(CardAppearance.normalize(patch.defaultAppearance().value())) : current.defaultAppearance();
        return persist(base, new PluginCatalogMapper.Row(type, current.listed(), name, description, style, width, height, revision,
                order == null ? 100 : order, Boolean.TRUE.equals(patch.recommended().or(current.recommended())), config, appearance));
    }

    /** 下架显式确认；上下架不重置已保存的覆盖值或修改任何卡片。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Entry changeListing(String type, long revision, boolean listed, boolean confirmed) {
        var base = requireTemplate(type);
        var current = checkRevision(catalog.lockExclusive(type), revision);
        if (!listed && !confirmed) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "PLUGIN_CONFIRM_REQUIRED", "请确认下架操作。");
        }
        if (listed == current.listed()) return entry(base, current);
        return persist(base, new PluginCatalogMapper.Row(type, listed, current.nameOverride(), current.descriptionOverride(),
                current.defaultStyle(), current.defaultWidth(), current.defaultHeight(), revision, current.sortOrder(), current.recommended(),
                current.defaultConfig(), current.defaultAppearance()));
    }

    private Entry persist(CardDefinition base, PluginCatalogMapper.Row row) {
        if (catalog.update(row) != 1) throw conflict();
        return entry(base, new PluginCatalogMapper.Row(row.type(), row.listed(), row.nameOverride(), row.descriptionOverride(),
                row.defaultStyle(), row.defaultWidth(), row.defaultHeight(), row.revision() + 1, row.sortOrder(), row.recommended(), row.defaultConfig(), row.defaultAppearance()));
    }

    private static String encode(JsonNode value) {
        return value == null || value.isEmpty() ? null : JSON.writeValueAsString(value);
    }

    // 模板只能预置非个人字段，不能把城市坐标、私人地址或搜索请求写入全站目录。
    private JsonNode validateConfig(CardDefinition base, JsonNode value) {
        if (value == null || value.isNull()) return null;
        if (!value.isObject() || value.size() > 1) throw invalid("模板配置不正确。");
        if (value.isEmpty()) return null;
        if (base.type().equals("weather") && value.path("unit").isString() &&
                ("C".equals(value.get("unit").stringValue()) || "F".equals(value.get("unit").stringValue()))) return value;
        if (base.type().equals("clock") && (base.defaultStyle().equals("world") && value.has("cities")
                || Set.of("digital", "flip", "calendar", "aurora").contains(base.defaultStyle()) && value.has("format")))
            return registry.require(base.type()).normalize(value);
        throw invalid("该模板不支持所选默认配置。");
    }

    private Entry entry(CardDefinition base, PluginCatalogMapper.Row row) {
        // 新代码的最小尺寸或样式集合可能变化。不兼容的覆盖仅在读取时回退，不改写管理员保存的值。
        var size = new CardDefinition.Size(effectiveSize(row.defaultWidth(), base.minSize().w(), GridRules.COLUMNS, base.defaultSize().w()),
                effectiveSize(row.defaultHeight(), base.minSize().h(), GridRules.MAX_ROWS, base.defaultSize().h()));
        var template = new Template(row.type(), registry.require(base.type()).definition().name(), base.type(), base.releaseVersion(), base.configVersion(),
                Objects.requireNonNullElse(row.nameOverride(), base.name()), Objects.requireNonNullElse(row.descriptionOverride(), base.description()),
                base.icon(), base.styles(), supports(base, row.defaultStyle()) ? row.defaultStyle() : base.defaultStyle(), size, base.minSize(),
                row.sortOrder(), row.recommended(), row.defaultConfig() == null ? null : validateConfig(base, JSON.readTree(row.defaultConfig())),
                row.defaultAppearance() == null ? null : CardAppearance.publicFields(JSON.readTree(row.defaultAppearance())));
        return new Entry(template, row.listed(), row.revision());
    }

    private static PluginCatalogMapper.Row checkRevision(PluginCatalogMapper.Row row, long revision) {
        row = requireRow(row);
        if (row.revision() != revision) throw conflict();
        return row;
    }

    private static PluginCatalogMapper.Row requireRow(PluginCatalogMapper.Row row) {
        if (row == null) throw new RequestFailure(HttpStatus.SERVICE_UNAVAILABLE, "PLUGIN_CATALOG_NOT_READY", "组件目录尚未初始化，请检查数据库迁移。");
        return row;
    }

    private static boolean supports(CardDefinition base, String style) {
        return style != null && base.styles().stream().anyMatch(candidate -> candidate.id().equals(style));
    }

    private static int effectiveSize(Integer value, int min, int max, int fallback) {
        return value != null && value >= min && value <= max ? value : fallback;
    }

    private static Integer checkSize(Integer value, int min, int max) {
        if (value != null && (value < min || value > max)) throw invalid("默认宽高超出允许范围。");
        return value;
    }

    private static String trim(String value, int limit, boolean allowEmpty) {
        if (value == null) return null;
        String text = value.strip();
        if ((!allowEmpty && text.isEmpty()) || text.codePointCount(0, text.length()) > limit || text.codePoints().anyMatch(
                c -> Character.isISOControl(c) || (c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE))) {
            throw invalid("组件名称或说明不合规，名称须为 1–64 字符，说明最多 200 字符。");
        }
        return text;
    }

    private static RequestFailure invalid(String message) {
        return new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_PLUGIN_DEFAULTS", message);
    }

    private static RequestFailure conflict() {
        return new RequestFailure(HttpStatus.CONFLICT, "PLUGIN_CATALOG_CONFLICT", "组件设置已被其他页面修改，请重新载入后再操作。");
    }

    public record Template(String templateId, String category, String type, String releaseVersion, int configVersion,
                           String name, String description, String icon, List<CardDefinition.Style> styles, String defaultStyle,
                           CardDefinition.Size defaultSize, CardDefinition.Size minSize, int sortOrder, boolean recommended,
                           JsonNode defaultConfig, JsonNode defaultAppearance) {}
    public record Entry(Template template, boolean listed, long revision) {}
    public record Field<T>(boolean supplied, T value) { T or(T fallback) { return supplied ? value : fallback; } }
    public record Patch(Field<String> name, Field<String> description, Field<String> defaultStyle,
                        Field<Integer> defaultWidth, Field<Integer> defaultHeight, Field<Integer> sortOrder,
                        Field<Boolean> recommended, Field<JsonNode> defaultConfig, Field<JsonNode> defaultAppearance) {}
}
