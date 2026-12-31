package wenrun.webStation.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.appearance.AppearanceModels;
import wenrun.webStation.appearance.AppearanceService;
import wenrun.webStation.card.CardDefinition;
import wenrun.webStation.card.CardMapper;
import wenrun.webStation.card.CardRow;
import wenrun.webStation.card.CardRules;
import wenrun.webStation.card.CardService;
import wenrun.webStation.card.PluginCatalogService;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.workspace.WorkspaceAccess;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class LayoutService {
    private static final Pattern CLIENT_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private final LayoutMapper layouts;
    private final CardMapper cards;
    private final CardRules rules;
    private final WorkspaceAccess workspaces;
    private final AppearanceService appearance;
    private final PluginCatalogService catalog;

    public LayoutService(LayoutMapper layouts, CardMapper cards, CardRules rules, WorkspaceAccess workspaces,
                         AppearanceService appearance, PluginCatalogService catalog) {
        this.layouts = layouts;
        this.cards = cards;
        this.rules = rules;
        this.workspaces = workspaces;
        this.appearance = appearance;
        this.catalog = catalog;
    }

    /** clientNetwork 由入口按本次请求算出（lan、wan 或 unknown），只用于编辑器预览里的网络状态，不参与任何校验。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot read(SessionIdentity identity, String clientNetwork) {
        return snapshot(identity, identity.workspaceId(), workspaces.revision(identity), clientNetwork, false);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot readGuest(SessionIdentity identity) {
        var guest = workspaces.guest(identity, false);
        return snapshot(identity, guest.id(), guest.revision(), "unknown", true);
    }

    private Snapshot snapshot(SessionIdentity identity, String workspaceId, long revision, String network, boolean guest) {
        // viewer 仅供管理页面核对会话；访客预览使用站点默认外观，绝不合并管理员的卡片库。
        var resolved = appearance.effective(guest ? null : identity);
        var rows = cards.findWorkspaceCards(workspaceId).stream().map(CardRow::toCard).toList();
        return new Snapshot(identity.viewer(), guest, resolved.name(), network, revision, GridRules.MAX_ROWS, resolved,
                new Grid(GridRules.COLUMNS, layouts.findSavedPositions(workspaceId)), rows,
                catalog.installedFor(rows.stream().map(CardService.Card::type).toList()));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Navigation readNavigation(SessionIdentity identity) {
        workspaces.revision(identity);
        var items = layouts.findSavedPositions(identity.workspaceId());
        // 不为首页读取未放置数据。位置和卡片同一快照读取，避免并发删除或保存造成断开的引用。
        var placed = cards.findWorkspaceCardsByIds(identity.workspaceId(), items.stream().map(GridPosition::cardId).toList());
        return new Navigation(new Grid(GridRules.COLUMNS, items), placed.stream().map(CardRow::toCard).toList());
    }

    @Transactional
    public Saved save(SessionIdentity identity, Save input) {
        workspaces.lockWriterAccount(identity);
        var selection = prepare(input);
        long revision = workspaces.lockOwnedWorkspace(identity);
        workspaces.requireRevision(revision, input.baseRevision());
        var ids = apply(identity.workspaceId(), input, selection, false);
        return new Saved(workspaces.advance(identity, revision), ids);
    }

    /** 仅在 AdminService 已锁定站点、重验管理员身份的发布事务内调用。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Saved publishGuest(SessionIdentity identity, Save input) {
        var selection = prepare(input);
        var guest = workspaces.guest(identity, true);
        workspaces.requireRevision(guest.revision(), input.baseRevision());
        var ids = apply(guest.id(), input, selection, true);
        return new Saved(workspaces.advanceGuest(guest), ids);
    }

    private PluginCatalogService.Selection prepare(Save input) {
        if (input.items().size() > CardRules.MAX_CARDS || input.newCards().size() > CardRules.MAX_CARDS
                || input.cardUpdates().size() > CardRules.MAX_CARDS) throw tooMany();
        input.cardUpdates().forEach(edit -> rules.rejectPublication(edit.input()));
        return catalog.lockForWrite(input.newCards().stream().map(NewCard::input).toList(),
                input.cardUpdates().stream().map(edit -> edit.input().style()).filter(Objects::nonNull).distinct().toList());
    }

    private Map<String, String> apply(String workspaceId, Save input, PluginCatalogService.Selection selection, boolean guest) {
        Set<String> existingIds = new HashSet<>();
        for (Item item : input.items()) if (item.cardId() != null) existingIds.add(item.cardId());
        for (Update edit : input.cardUpdates()) {
            // 访客工作区只保存本次发布的整页，不能借更新清单向页面之外写入资料。
            if (guest && !existingIds.contains(edit.cardId())) throw invalidReference();
            existingIds.add(edit.cardId());
        }
        var existing = new HashMap<String, CardRow>();
        cards.findWorkspaceCardsByIds(workspaceId, existingIds).forEach(row -> existing.put(row.getId(), row));
        if (existing.size() != existingIds.size()) {
            throw new RequestFailure(HttpStatus.NOT_FOUND, "CARD_NOT_FOUND", "未找到该卡片。");
        }

        var created = new LinkedHashMap<String, CardRow>();
        for (NewCard create : input.newCards()) {
            if (!CLIENT_ID.matcher(create.clientId()).matches() || created.containsKey(create.clientId())) throw invalidReference();
            var resolved = selection.defaults(create.input());
            created.put(create.clientId(), rules.prepareNew(workspaceId, resolved, resolved.style()));
        }
        var finalCards = new HashMap<>(existing);
        var switched = new HashSet<String>();

        long bytesDelta = created.values().stream().mapToLong(CardRow::getDataBytes).sum();
        var changedIds = new HashSet<String>();
        var changed = new ArrayList<CardRow>();
        for (Update edit : input.cardUpdates()) {
            if (!changedIds.add(edit.cardId())) throw invalidReference();
            CardRow before = existing.get(edit.cardId());
            CardRow after = rules.prepareEdit(before, edit.input());
            if (after != before) {
                selection.checkSwitch(before, after);
                if (!before.getStyle().equals(after.getStyle())) switched.add(edit.cardId());
                finalCards.put(edit.cardId(), after);
                bytesDelta += (long) after.getDataBytes() - before.getDataBytes();
                changed.add(after);
            }
        }
        // 按最终款式校验；历史小卡允许原尺寸移动，但不能继续缩小或借换款绕过最小尺寸。
        var saved = new HashMap<String, GridPosition>();
        if (!existing.isEmpty()) layouts.findSavedPositions(workspaceId).forEach(p -> saved.put(p.cardId(), p));
        var positions = validatePositions(input.items(), finalCards, created, saved, switched);
        if (guest) {
            // 整页替换按最终集合计量，允许一次发布同时移除旧卡和添加新卡。
            rules.checkQuota(positions.size(), existing.values().stream().mapToLong(CardRow::getDataBytes).sum() + bytesDelta);
            created.values().forEach(rules::checkGuestCard);
            changed.forEach(rules::checkGuestCard);
        } else if (!created.isEmpty() || bytesDelta > 0) {
            var usage = cards.measureUsage(workspaceId);
            rules.checkQuota(usage.cardCount() + created.size(), usage.dataBytes() + bytesDelta);
        }

        // 完整候选、归属、插件和总配额都通过后才写入。新增、属性、位置和修订号任何一步失败都回滚。
        if (!created.isEmpty()) verifyCount(cards.insertNewCards(List.copyOf(created.values())), created.size());
        for (CardRow row : changed) verifyCount(cards.updateDetails(row), 1);
        layouts.deleteWorkspacePositions(workspaceId);
        if (!positions.isEmpty()) verifyCount(layouts.insertPositions(workspaceId, positions), positions.size());
        // 个人画布移出仅取消摆放。访客没有另外的资料库，发布后才清理本页移出的独立实例。
        if (guest) layouts.deleteUnplacedGuestCards(workspaceId);
        var idMap = new LinkedHashMap<String, String>();
        created.forEach((key, row) -> idMap.put(key, row.getId()));
        return idMap;
    }

    private List<LayoutMapper.PositionRow> validatePositions(List<Item> items, Map<String, CardRow> existing,
                                                             Map<String, CardRow> created, Map<String, GridPosition> saved,
                                                             Set<String> switched) {
        var grid = new GridRules();
        var seen = new HashSet<String>();
        var usedNew = new HashSet<String>();
        var result = new ArrayList<LayoutMapper.PositionRow>(items.size());
        for (Item item : items) {
            if ((item.cardId() == null) == (item.clientId() == null)) throw invalidReference();
            CardRow card = item.cardId() != null ? existing.get(item.cardId()) : created.get(item.clientId());
            if (card == null) throw invalidReference();
            if (!seen.add(card.getId())) throw GridRules.invalid("GRID_DUPLICATE_CARD", "同一张卡片只能放置一次。");
            if (item.clientId() != null) usedNew.add(item.clientId());
            var position = new GridPosition(card.getId(), item.x(), item.y(), item.w(), item.h());
            var min = rules.definition(card.getType()).minimum(card.getStyle());
            var prior = saved.get(card.getId());
            if (prior != null && !switched.contains(card.getId()))
                min = new CardDefinition.Size(Math.min(prior.w(), min.w()), Math.min(prior.h(), min.h()));
            grid.place(position, min);
            result.add(new LayoutMapper.PositionRow(UUID.randomUUID().toString(), position));
        }
        // 未落到画布的临时引用不入库；防止配置成功、放置失败后出现幽灵资料。
        if (usedNew.size() != created.size()) throw invalidReference();
        return result;
    }

    public static RequestFailure tooMany() {
        return GridRules.invalid("LAYOUT_LIMIT", "布局请求中最多包含 1000 张卡片。");
    }

    private static RequestFailure invalidReference() {
        return GridRules.invalid("LAYOUT_REFERENCE", "布局包含无效或重复的卡片引用。");
    }

    private static void verifyCount(int actual, int expected) {
        if (actual != expected) throw new IllegalStateException("布局保存写入行数异常。");
    }

    public record Item(String cardId, String clientId, int x, int y, int w, int h) {}
    public record NewCard(String clientId, CardService.Create input) {}
    public record Update(String cardId, CardService.Edit input) {}
    public record Save(long baseRevision, List<Item> items, List<NewCard> newCards, List<Update> cardUpdates) {}
    public record Saved(long revision, Map<String, String> newCardIds) {}
    public record Grid(int columns, List<GridPosition> items) {}
    public record Snapshot(SessionIdentity.Viewer viewer, boolean canPublish, String siteName, String clientNetwork, long revision, int maxRows,
                           AppearanceModels.View appearance, Grid layout, List<CardService.Card> cards, List<CardDefinition> installed) {}
    public record Navigation(Grid layout, List<CardService.Card> cards) {}
}
