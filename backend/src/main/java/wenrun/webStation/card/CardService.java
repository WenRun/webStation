package wenrun.webStation.card;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.layout.LayoutMapper;
import wenrun.webStation.workspace.WorkspaceAccess;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class CardService {
    private static final int PAGE_SIZE = 25;
    private static final int MAX_PAGE = (CardRules.MAX_CARDS + PAGE_SIZE - 1) / PAGE_SIZE;
    private static final Pattern CARD_ID = Pattern.compile("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}");

    private final CardMapper cards;
    private final LayoutMapper layouts;
    private final WorkspaceAccess workspaces;
    private final CardRules rules;
    private final PluginCatalogService catalog;

    public CardService(CardMapper cards, LayoutMapper layouts, WorkspaceAccess workspaces, CardRules rules, PluginCatalogService catalog) {
        this.cards = cards;
        this.layouts = layouts;
        this.workspaces = workspaces;
        this.rules = rules;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page search(SessionIdentity identity, String type, String query, int page) {
        String term = query.strip();
        if (page < 1 || page > MAX_PAGE || !CardRules.validText(term)) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "卡片搜索条件或页码不正确。");
        }
        if (type != null) rules.definition(type);
        // 列表、摆放计数、已保存的摆放状态和修订号来自同一快照，避免用旧资料配新修订号写回。
        long revision = workspaces.revision(identity);
        List<Summary> rows = cards.findPage(identity.workspaceId(), type, term, (page - 1) * PAGE_SIZE, PAGE_SIZE + 1);
        return new Page(identity.viewer(), false, revision, rows.stream().limit(PAGE_SIZE).toList(), page, PAGE_SIZE,
                rows.size() > PAGE_SIZE, cards.countPlacement(identity.workspaceId()), catalog.installedFor(cards.usedTypes(identity.workspaceId())));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CardSnapshot read(SessionIdentity identity, String id) {
        long revision = workspaces.revision(identity);
        return new CardSnapshot(revision, findOwned(identity, id).toCard());
    }

    @Transactional
    public CardSnapshot create(SessionIdentity identity, long baseRevision, Create input) {
        // 个人卡片始终私有。
        workspaces.lockWriterAccount(identity);
        var resolved = catalog.lockForWrite(List.of(input), List.of()).defaults(input);
        long revision = workspaces.lockOwnedWorkspace(identity);
        workspaces.requireRevision(revision, baseRevision);
        CardRow row = rules.prepareNew(identity.workspaceId(), resolved, resolved.style());
        var usage = cards.measureUsage(identity.workspaceId());
        rules.checkQuota(usage.cardCount() + 1, usage.dataBytes() + row.getDataBytes());
        requireOne(cards.insert(row));
        return new CardSnapshot(workspaces.advance(identity, revision), row.toCard());
    }

    @Transactional
    public CardSnapshot update(SessionIdentity identity, String id, long baseRevision, Edit input) {
        rules.rejectPublication(input);
        workspaces.lockWriterAccount(identity);
        var selection = catalog.lockForWrite(List.of(), input.style() == null ? List.of() : List.of(input.style()));
        long revision = workspaces.lockOwnedWorkspace(identity);
        CardRow existing = findOwned(identity, id);
        workspaces.requireRevision(revision, baseRevision);
        CardRow updated = rules.prepareEdit(existing, input);
        if (updated != existing) {
            selection.checkSwitch(existing, updated);
            if (!existing.getStyle().equals(updated.getStyle())) {
                // 数据管理无法调整位置，已放置的卡片必须先在画布留出目标款式的空间。
                var min = rules.definition(updated.getType()).minimum(updated.getStyle());
                if (layouts.findSavedPositions(identity.workspaceId()).stream()
                        .anyMatch(p -> p.cardId().equals(id) && (p.w() < min.w() || p.h() < min.h())))
                    throw new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "GRID_MIN_SIZE",
                            "请先在布局配置中将卡片放大至 " + min.w() + "×" + min.h() + " 或更大。");
            }
            // 只在资料变大时再查配额；超限工作区仍可缩减资料。
            int growth = updated.getDataBytes() - existing.getDataBytes();
            if (growth > 0) {
                var usage = cards.measureUsage(identity.workspaceId());
                rules.checkQuota(usage.cardCount(), usage.dataBytes() + growth);
            }
            requireOne(cards.updateDetails(updated));
        }
        return new CardSnapshot(workspaces.advance(identity, revision), updated.toCard());
    }

    @Transactional
    public void delete(SessionIdentity identity, String id, long baseRevision) {
        long revision = workspaces.lockForWrite(identity);
        findOwned(identity, id);
        workspaces.requireRevision(revision, baseRevision);
        // 显式移除同工作区中的摆放；没有外键，也不会留下旧画布能引用的半删除记录。
        layouts.deleteCardPosition(identity.workspaceId(), id);
        requireOne(cards.delete(ownedCard(identity, id)));
        workspaces.advance(identity, revision);
    }

    private CardRow findOwned(SessionIdentity identity, String id) {
        // 他人的 ID 和不存在的 ID 均返回 404，不能借错误推断全站卡片是否存在。
        CardRow row = CARD_ID.matcher(id).matches() ? cards.selectOne(ownedCard(identity, id)) : null;
        if (row == null) throw notFound();
        return row;
    }

    static RequestFailure notFound() {
        return new RequestFailure(HttpStatus.NOT_FOUND, "CARD_NOT_FOUND", "未找到该卡片。");
    }

    private static LambdaQueryWrapper<CardRow> ownedCard(SessionIdentity identity, String id) {
        return Wrappers.<CardRow>lambdaQuery().eq(CardRow::getWorkspaceId, identity.workspaceId()).eq(CardRow::getId, id);
    }

    private static void requireOne(int affected) {
        if (affected != 1) throw new IllegalStateException("工作区写入行数异常，撤销本次卡片变更。");
    }

    public record Create(String type, String title, String style, JsonNode config, JsonNode appearance) {}
    public record Edit(String title, String style, JsonNode config, Boolean isPublic, JsonNode appearance) {}
    public record Card(String id, String type, int configVersion, String title, String style, boolean isPublic, JsonNode config,
                       JsonNode appearance) {}
    public record CardSnapshot(long revision, Card card) {}
    /** 列的顺序须与组件顺序一致：MyBatis 按位置和类型把查询列绑定到记录构造器。lanUrl、wanUrl 仅供本人数据管理页展示。 */
    public record Summary(String id, String type, String title, String style, boolean placed, boolean isPublic, String lanUrl, String wanUrl) {}
    public record Counts(long total, long placed) {}
    public record Page(SessionIdentity.Viewer viewer, boolean canPublish, long revision, List<Summary> items, int page, int size, boolean hasMore,
                       Counts counts, List<CardDefinition> installed) {}
}
