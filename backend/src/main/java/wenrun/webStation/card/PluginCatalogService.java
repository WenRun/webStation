package wenrun.webStation.card;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.layout.GridRules;

@Service
public class PluginCatalogService {
    private final CardPluginRegistry registry;
    private final PluginCatalogMapper catalog;

    public PluginCatalogService(CardPluginRegistry registry, PluginCatalogMapper catalog) {
        this.registry = registry;
        this.catalog = catalog;
    }

    public List<CardDefinition> listed() {
        return adminList().stream().filter(Entry::listed).map(Entry::template).toList();
    }

    public List<Entry> adminList() {
        var rows = catalog.list().stream().collect(Collectors.toMap(PluginCatalogMapper.Row::type, Function.identity()));
        // 目录行只能覆盖编译进应用的组件，不能靠数据库记录引入新类型。
        return registry.definitions().stream().map(definition -> entry(definition, requireRow(rows.get(definition.type())))).toList();
    }

    public List<CardDefinition> installedFor(Collection<String> types) {
        var used = Set.copyOf(types);
        return registry.definitions().stream().filter(type -> used.contains(type.type())).toList();
    }

    public String auditType(String type) {
        return registry.find(type).isPresent() ? type : null;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, CardDefinition> lockForCreation(Collection<String> types) {
        var result = new LinkedHashMap<String, CardDefinition>();
        // 只对实际新增类型加共享锁，按标识排序，并持有到卡片事务提交；不让旧页面绕过已提交的下架。
        for (String type : types.stream().distinct().sorted().toList()) {
            var base = registry.require(type).definition();
            var row = requireRow(catalog.lockShared(type));
            if (!row.listed()) throw new RequestFailure(HttpStatus.CONFLICT, "PLUGIN_NOT_LISTED", "此组件已下架，暂不能新建；已有卡片不受影响。");
            result.put(type, entry(base, row).template());
        }
        return result;
    }

    /** 仅由管理员审计事务调用：同一行的修改、锁以及审计必须一起提交。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Entry changeDefaults(String type, long revision, Patch patch) {
        var base = registry.require(type).definition();
        var current = checkRevision(catalog.lockExclusive(type), revision);
        var name = trim(patch.name().or(current.nameOverride()), 64, false);
        var description = trim(patch.description().or(current.descriptionOverride()), 200, true);
        var style = patch.defaultStyle().or(current.defaultStyle());
        if (patch.defaultStyle().supplied() && style != null && !supports(base, style)) {
            throw invalid("此组件不支持所选样式。");
        }
        var width = patch.defaultWidth().supplied() ? checkSize(patch.defaultWidth().value(), base.minSize().w(), GridRules.COLUMNS) : current.defaultWidth();
        var height = patch.defaultHeight().supplied() ? checkSize(patch.defaultHeight().value(), base.minSize().h(), GridRules.MAX_ROWS) : current.defaultHeight();
        return persist(base, new PluginCatalogMapper.Row(type, current.listed(), name, description, style, width, height, revision));
    }

    /** 下架显式确认；上下架不重置已保存的覆盖值或修改任何卡片。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Entry changeListing(String type, long revision, boolean listed, boolean confirmed) {
        var base = registry.require(type).definition();
        var current = checkRevision(catalog.lockExclusive(type), revision);
        if (!listed && !confirmed) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "PLUGIN_CONFIRM_REQUIRED", "请确认下架操作。");
        }
        if (listed == current.listed()) return entry(base, current);
        return persist(base, new PluginCatalogMapper.Row(type, listed, current.nameOverride(), current.descriptionOverride(),
                current.defaultStyle(), current.defaultWidth(), current.defaultHeight(), revision));
    }

    private Entry persist(CardDefinition base, PluginCatalogMapper.Row row) {
        if (catalog.update(row) != 1) throw conflict();
        return entry(base, new PluginCatalogMapper.Row(row.type(), row.listed(), row.nameOverride(), row.descriptionOverride(),
                row.defaultStyle(), row.defaultWidth(), row.defaultHeight(), row.revision() + 1));
    }

    private static Entry entry(CardDefinition base, PluginCatalogMapper.Row row) {
        // 新代码的最小尺寸或样式集合可能变化。不兼容的覆盖仅在读取时回退，不改写管理员保存的值。
        var size = new CardDefinition.Size(effectiveSize(row.defaultWidth(), base.minSize().w(), GridRules.COLUMNS, base.defaultSize().w()),
                effectiveSize(row.defaultHeight(), base.minSize().h(), GridRules.MAX_ROWS, base.defaultSize().h()));
        var template = new CardDefinition(base.type(), base.releaseVersion(), base.configVersion(),
                Objects.requireNonNullElse(row.nameOverride(), base.name()), Objects.requireNonNullElse(row.descriptionOverride(), base.description()),
                base.icon(), base.styles(), supports(base, row.defaultStyle()) ? row.defaultStyle() : base.defaultStyle(), size, base.minSize());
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

    public record Entry(CardDefinition template, boolean listed, long revision) {}
    public record Field<T>(boolean supplied, T value) { T or(T fallback) { return supplied ? value : fallback; } }
    public record Patch(Field<String> name, Field<String> description, Field<String> defaultStyle,
                        Field<Integer> defaultWidth, Field<Integer> defaultHeight) {}
}
