package wenrun.webStation.card;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.account.AccountSessionMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.workspace.WorkspaceMapper;

@Service
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class CardService {
    private static final int MAX_CARDS = 1_000;
    private static final int MAX_DATA_BYTES = 2 * 1024 * 1024;
    private static final int MAX_TITLE_LENGTH = 64;
    private static final int PAGE_SIZE = 25;
    private static final int MAX_PAGE = (MAX_CARDS + PAGE_SIZE - 1) / PAGE_SIZE;
    private static final Pattern CARD_ID = Pattern.compile("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}");

    private final CardMapper cards;
    private final WorkspaceMapper workspaces;
    private final AccountSessionMapper accounts;
    private final CardPluginRegistry plugins;
    private final JsonMapper json;

    public CardService(CardMapper cards, WorkspaceMapper workspaces, AccountSessionMapper accounts,
                       CardPluginRegistry plugins, JsonMapper json) {
        this.cards = cards;
        this.workspaces = workspaces;
        this.accounts = accounts;
        this.plugins = plugins;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page search(SessionIdentity identity, String type, String query, int page) {
        String term = query.strip();
        if (page < 1 || page > MAX_PAGE || !validText(term)) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "卡片搜索条件或页码不正确。");
        }
        if (type != null) plugins.require(type);
        // 列表和修订号必须来自同一快照，否则客户端可能拿着旧资料和新修订号覆盖别处的提交。
        long revision = readRevision(identity);
        List<Summary> rows = cards.findPage(identity.workspaceId(), type, term, (page - 1) * PAGE_SIZE, PAGE_SIZE + 1);
        return new Page(identity.viewer(), revision, rows.stream().limit(PAGE_SIZE).toList(), page, PAGE_SIZE,
                rows.size() > PAGE_SIZE);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CardSnapshot read(SessionIdentity identity, String id) {
        long revision = readRevision(identity);
        return new CardSnapshot(revision, toCard(findOwned(identity, id)));
    }

    @Transactional
    public CardSnapshot create(SessionIdentity identity, long baseRevision, Create input) {
        CardPlugin plugin = plugins.require(input.type());
        CardDefinition definition = plugin.definition();
        Card card = new Card(UUID.randomUUID().toString(), definition.type(), definition.configVersion(),
                title(input.title()), input.style() == null ? definition.defaultStyle() : style(definition, input.style()),
                false, plugin.normalize(input.config()));
        long revision = lockForWrite(identity);
        requireRevision(revision, baseRevision);
        CardRow row = checkQuota(identity, card, null);
        requireOne(cards.insert(row));
        return new CardSnapshot(advanceRevision(identity, revision), card);
    }

    @Transactional
    public CardSnapshot update(SessionIdentity identity, String id, long baseRevision, Edit input) {
        long revision = lockForWrite(identity);
        CardRow existing = findOwned(identity, id);
        requireRevision(revision, baseRevision);
        CardPlugin plugin = plugins.require(existing.getType());
        CardDefinition definition = plugin.definition();
        if (existing.getConfigVersion() != definition.configVersion()) {
            throw new RequestFailure(HttpStatus.CONFLICT, "UNSUPPORTED_CARD_CONFIG_VERSION", "当前版本不能编辑这张卡片。");
        }
        Card before = toCard(existing);
        // 配置作为整体替换，省略某个地址即可清除它；不合并可能已过时的私有字段。
        Card card = new Card(id, before.type(), before.configVersion(),
                input.title() == null ? before.title() : title(input.title()),
                input.style() == null ? before.style() : style(definition, input.style()), before.isPublic(),
                input.config() == null ? before.config() : plugin.normalize(input.config()));
        if (!card.equals(before)) requireOne(cards.updateDetails(checkQuota(identity, card, existing)));
        return new CardSnapshot(advanceRevision(identity, revision), card);
    }

    @Transactional
    public void delete(SessionIdentity identity, String id, long baseRevision) {
        long revision = lockForWrite(identity);
        findOwned(identity, id);
        requireRevision(revision, baseRevision);
        requireOne(cards.delete(ownedCard(identity, id)));
        advanceRevision(identity, revision);
    }

    private long readRevision(SessionIdentity identity) {
        Long revision = workspaces.findOwnedRevision(identity.workspaceId(), identity.userId());
        if (revision == null) throw staleSession();
        return revision;
    }

    private long lockForWrite(SessionIdentity identity) {
        // 先账号、后工作区：与停用、撤销会话等操作串行化，也将卡片、配额与修订号纳入同一事务。
        if (accounts.lockActiveAccount(identity.userId(), identity.sessionEpoch()) == null) throw staleSession();
        Long revision = workspaces.lockOwnedRevision(identity.workspaceId(), identity.userId());
        if (revision == null) throw staleSession();
        return revision;
    }

    private CardRow findOwned(SessionIdentity identity, String id) {
        // 他人的 ID 和不存在的 ID 都返回 404；不根据全局卡片存在与否改变错误类型。
        CardRow row = CARD_ID.matcher(id).matches() ? cards.selectOne(ownedCard(identity, id)) : null;
        if (row == null) throw new RequestFailure(HttpStatus.NOT_FOUND, "CARD_NOT_FOUND", "未找到该卡片。");
        return row;
    }

    private static LambdaQueryWrapper<CardRow> ownedCard(
            SessionIdentity identity, String id) {
        return Wrappers.<CardRow>lambdaQuery().eq(CardRow::getWorkspaceId, identity.workspaceId()).eq(CardRow::getId, id);
    }

    private CardRow checkQuota(SessionIdentity identity, Card card, CardRow existing) {
        // 用规范化实例的紧凑 UTF-8 JSON 计量，不受 MySQL JSON 内部编码和输出填充空格影响。
        int bytes = json.writeValueAsBytes(card).length;
        var usage = cards.measureUsage(identity.workspaceId());
        if (existing == null && usage.cardCount() >= MAX_CARDS) {
            throw new RequestFailure(HttpStatus.CONFLICT, "CARD_COUNT_LIMIT", "每个工作区最多保存 1000 张卡片。");
        }
        long replacedBytes = existing == null ? 0 : existing.getDataBytes();
        if (usage.dataBytes() - replacedBytes + bytes > MAX_DATA_BYTES) {
            throw new RequestFailure(HttpStatus.CONFLICT, "CARD_DATA_LIMIT", "卡片资料超出工作区 2 MiB 限额，请清理一些资料后重试。");
        }
        return new CardRow(identity.workspaceId(), card, bytes);
    }

    private long advanceRevision(SessionIdentity identity, long revision) {
        requireOne(workspaces.advanceRevision(identity.workspaceId(), identity.userId(), revision));
        return revision + 1;
    }

    private static void requireRevision(long revision, long baseRevision) {
        if (baseRevision != revision) {
            throw new RequestFailure(HttpStatus.CONFLICT, "REVISION_CONFLICT", "卡片资料已变更，请读取最新资料后重新操作。");
        }
    }

    private static void requireOne(int affected) {
        if (affected != 1) throw new IllegalStateException("工作区写入行数异常，撤销本次卡片变更。");
    }

    private static RequestFailure staleSession() {
        return new RequestFailure(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "会话已失效，请重新登录。");
    }

    private static String title(String value) {
        String trimmed = value.strip();
        if (trimmed.isEmpty() || !validText(trimmed)) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_TITLE", "请输入卡片名称，不超过 64 个字符。");
        }
        return trimmed;
    }

    private static boolean validText(String value) {
        return value.codePointCount(0, value.length()) <= MAX_TITLE_LENGTH && value.codePoints().noneMatch(
                c -> Character.isISOControl(c) || (c >= Character.MIN_SURROGATE && c <= Character.MAX_SURROGATE));
    }

    private static String style(CardDefinition definition, String value) {
        if (definition.styles().stream().noneMatch(option -> option.id().equals(value))) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_CARD_STYLE", "请选择该卡片类型支持的样式。");
        }
        return value;
    }

    private static Card toCard(CardRow row) {
        return new Card(row.getId(), row.getType(), row.getConfigVersion(), row.getTitle(), row.getStyle(), row.getIsPublic(), row.getConfig());
    }

    public record Create(String type, String title, String style, JsonNode config) {}
    public record Edit(String title, String style, JsonNode config) {}
    public record Card(String id, String type, int configVersion, String title, String style, boolean isPublic, JsonNode config) {}
    public record CardSnapshot(long revision, Card card) {}
    public record Summary(String id, String type, String title, String style) {}
    public record Page(SessionIdentity.Viewer viewer, long revision, List<Summary> items, int page, int size, boolean hasMore) {}
}
