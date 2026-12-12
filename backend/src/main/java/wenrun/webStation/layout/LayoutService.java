package wenrun.webStation.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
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
import wenrun.webStation.site.PublicSiteService;
import wenrun.webStation.workspace.WorkspaceAccess;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class LayoutService {
    private static final Pattern CLIENT_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private final LayoutMapper layouts;
    private final CardMapper cards;
    private final CardRules rules;
    private final WorkspaceAccess workspaces;
    private final PublicSiteService site;
    private final AppearanceService appearance;
    private final PluginCatalogService catalog;

    public LayoutService(LayoutMapper layouts, CardMapper cards, CardRules rules, WorkspaceAccess workspaces,
                         PublicSiteService site, AppearanceService appearance, PluginCatalogService catalog) {
        this.layouts = layouts;
        this.cards = cards;
        this.rules = rules;
        this.workspaces = workspaces;
        this.site = site;
        this.appearance = appearance;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot read(SessionIdentity identity) {
        // 编辑器需同时取到已放置和未放置的本人卡片；所有资料与修订号来自同一快照，受工作区配额约束。
        long revision = workspaces.revision(identity);
        var resolved = appearance.effective(identity);
        var ownCards = cards.findWorkspaceCards(identity.workspaceId()).stream().map(CardRow::toCard).toList();
        return new Snapshot(identity.viewer(), workspaces.canPublish(identity), resolved.name(), site.lanOrigins(), revision, GridRules.MAX_ROWS, resolved,
                new Grid(GridRules.COLUMNS, layouts.findSavedPositions(identity.workspaceId())), ownCards,
                catalog.installedFor(ownCards.stream().map(CardService.Card::type).toList()));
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
        boolean changesPublication = input.newCards().stream().anyMatch(card -> card.input().isPublic() != null)
                || input.cardUpdates().stream().anyMatch(card -> card.input().isPublic() != null);
        if (input.items().size() > CardRules.MAX_CARDS || input.newCards().size() > CardRules.MAX_CARDS
                || input.cardUpdates().size() > CardRules.MAX_CARDS) throw tooMany();
        workspaces.lockWriterAccount(identity, changesPublication);
        var creation = catalog.lockForCreation(input.newCards().stream().map(card -> card.input().type()).toList());
        long revision = workspaces.lockOwnedWorkspace(identity);
        workspaces.requireRevision(revision, input.baseRevision());
        return apply(identity, input, revision, creation);
    }

    private Saved apply(SessionIdentity identity, Save input, long revision, Map<String, CardDefinition> creation) {
        String workspaceId = identity.workspaceId();
        Set<String> existingIds = new HashSet<>();
        for (Item item : input.items()) if (item.cardId() != null) existingIds.add(item.cardId());
        for (Update edit : input.cardUpdates()) existingIds.add(edit.cardId());
        var existing = new HashMap<String, CardRow>();
        cards.findWorkspaceCardsByIds(workspaceId, existingIds).forEach(row -> existing.put(row.getId(), row));
        if (existing.size() != existingIds.size()) {
            throw new RequestFailure(HttpStatus.NOT_FOUND, "CARD_NOT_FOUND", "未找到该卡片。");
        }

        var created = new LinkedHashMap<String, CardRow>();
        for (NewCard create : input.newCards()) {
            if (!CLIENT_ID.matcher(create.clientId()).matches() || created.containsKey(create.clientId())) throw invalidReference();
            created.put(create.clientId(), rules.prepareNew(workspaceId, create.input(), creation.get(create.input().type()).defaultStyle()));
        }
        List<LayoutMapper.PositionRow> positions = validatePositions(input.items(), existing, created);

        long bytesDelta = created.values().stream().mapToLong(CardRow::getDataBytes).sum();
        var changedIds = new HashSet<String>();
        var changed = new ArrayList<CardRow>();
        for (Update edit : input.cardUpdates()) {
            if (!changedIds.add(edit.cardId())) throw invalidReference();
            CardRow before = existing.get(edit.cardId());
            CardRow after = rules.prepareEdit(before, edit.input());
            if (after != before) {
                bytesDelta += (long) after.getDataBytes() - before.getDataBytes();
                changed.add(after);
            }
        }
        if (!created.isEmpty() || bytesDelta > 0) {
            var usage = cards.measureUsage(workspaceId);
            rules.checkQuota(usage.cardCount() + created.size(), usage.dataBytes() + bytesDelta);
        }

        // 完整候选、归属、插件和总配额都通过后才写入。新增、属性、位置和修订号任何一步失败都回滚。
        if (!created.isEmpty()) verifyCount(cards.insertNewCards(List.copyOf(created.values())), created.size());
        for (CardRow row : changed) verifyCount(cards.updateDetails(row), 1);
        layouts.deleteWorkspacePositions(workspaceId);
        if (!positions.isEmpty()) verifyCount(layouts.insertPositions(workspaceId, positions), positions.size());
        long savedRevision = workspaces.advance(identity, revision);
        var idMap = new LinkedHashMap<String, String>();
        created.forEach((key, row) -> idMap.put(key, row.getId()));
        return new Saved(savedRevision, idMap);
    }

    private List<LayoutMapper.PositionRow> validatePositions(List<Item> items, Map<String, CardRow> existing,
                                                             Map<String, CardRow> created) {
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
            grid.place(position, rules.definition(card.getType()).minSize());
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
    public record Snapshot(SessionIdentity.Viewer viewer, boolean canPublish, String siteName, List<String> lanOrigins, long revision, int maxRows,
                           AppearanceModels.View appearance, Grid layout, List<CardService.Card> cards, List<CardDefinition> installed) {}
    public record Navigation(Grid layout, List<CardService.Card> cards) {}
}
