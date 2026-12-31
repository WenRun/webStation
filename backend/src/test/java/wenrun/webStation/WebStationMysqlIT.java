package wenrun.webStation;

import static org.assertj.core.api.Assertions.assertThat;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zaxxer.hikari.HikariDataSource;
import wenrun.webStation.account.AccountCredentials;
import wenrun.webStation.account.AccountSessionMapper;
import wenrun.webStation.account.UserMapper;
import wenrun.webStation.account.UserRow;
import wenrun.webStation.admin.AdminMapper;
import wenrun.webStation.bootstrap.DatabaseMigration;
import wenrun.webStation.bootstrap.FirstAdminInitializer;
import wenrun.webStation.card.CardService;
import wenrun.webStation.http.AuthenticatedSessionFixture;
import wenrun.webStation.media.ImageFixture;
import wenrun.webStation.media.MediaGarbageCollector;
import wenrun.webStation.transfer.ImportStageCleanup;
import wenrun.webStation.workspace.WorkspaceMapper;
import wenrun.webStation.workspace.WorkspaceRow;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("dev")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WebStationMysqlIT {
    private static final Path STORAGE = temporaryStorage();
    private static final Pattern TEST_URL = Pattern.compile("jdbc:mysql://(?:localhost|127\\.0\\.0\\.1):[0-9]+/webstation_test_[a-zA-Z0-9_]+(?:\\?[^;\\s]*)?");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    @LocalServerPort int port;
    @Autowired DataSource dataSource;
    @Autowired UserMapper users;
    @Autowired WorkspaceMapper workspaces;
    @Autowired AdminMapper adminMapper;
    @Autowired FirstAdminInitializer firstAdmin;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcIndexedSessionRepository sessions;
    @Autowired AccountSessionMapper identities;
    @Autowired JsonMapper json;
    @Autowired MediaGarbageCollector mediaCleanup;
    @Autowired ImportStageCleanup importCleanup;

    @DynamicPropertySource
    static void useExplicitTestDatabase(DynamicPropertyRegistry properties) {
        // 不复用应用的数据库连接变量；只允许专用回环测试库。
        String url = requireEnv("WEBSTATION_TEST_MYSQL_URL");
        if (!TEST_URL.matcher(url).matches()) {
            throw new IllegalArgumentException("mysql-it 仅接收 localhost/127.0.0.1 上的独立 webstation_test_* 数据库。");
        }
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> requireEnv("WEBSTATION_TEST_MYSQL_USERNAME"));
        properties.add("spring.datasource.password", () -> requireEnv("WEBSTATION_TEST_MYSQL_PASSWORD"));
        properties.add("webstation.storage.root", STORAGE::toString);
        // 集成测试不访问外部天气服务，避免开发环境配置影响隔离断言。
        properties.add("webstation.weather.enabled", () -> false);
    }

    @BeforeAll
    void migrateExplicitly() throws Exception {
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(get("/livez").statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()", Long.class))
                .as("Only run this integration test against a fresh disposable schema")
                .isZero();
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        var unavailable = get("/api/home");
        assertThat(unavailable.statusCode()).isEqualTo(503);
        assertThat(unavailable.body()).contains("DATABASE_UNAVAILABLE").doesNotContain("site_appearance", "jdbc:");
        // 测速探针不依赖数据库和会话：建表前就能访问，也不会给访客建立会话。
        var ping = get("/api/ping");
        assertThat(ping.statusCode()).isEqualTo(200);
        assertThat(ping.body()).contains("\"code\":\"OK\"", "\"data\":null");
        assertThat(ping.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(ping.headers().firstValue("Set-Cookie")).isEmpty();

        // 模拟已经执行过 V1 的开发库，先写入真实关联记录，再升级，不改历史脚本。
        assertThat(Flyway.configure().dataSource(dataSource).target("1").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        String userId = UUID.randomUUID().toString();
        String workspaceId = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO users (id, username, username_key, password_hash, role, status)
                VALUES (?, 'LegacyMember', 'legacymember', 'test-only', 'MEMBER', 'ACTIVE')
                """, userId);
        jdbc.update("INSERT INTO workspaces (id, owner_user_id, revision) VALUES (?, ?, 7)", workspaceId, userId);
        String retainedSessionId = createSessionWithAttribute(sessions, "retained");

        assertThat(Flyway.configure().dataSource(dataSource).target("2").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        assertThat(Flyway.configure().dataSource(dataSource).target("3").load().migrate().migrationsExecuted).isEqualTo(1);
        jdbc.update("INSERT INTO user_profiles (id, user_id, email) VALUES (?, ?, 'legacy@example.test')", UUID.randomUUID().toString(), userId);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        assertThat(Flyway.configure().dataSource(dataSource).target("4").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'card_instances'
                """, Long.class)).isZero();
        assertThat(Flyway.configure().dataSource(dataSource).target("5").load().migrate().migrationsExecuted).isEqualTo(1);
        var existingCard = fixtureCard("迁移前卡片", json.createObjectNode().put("wanUrl", "https://retained.test/"));
        jdbc.update("""
                INSERT INTO card_instances (id, workspace_id, type, config_version, title, style, config, data_bytes)
                VALUES (?, ?, 'link', 1, ?, 'light', ?, ?)
                """, existingCard.id(), workspaceId, existingCard.title(), json.writeValueAsString(existingCard.config()), json.writeValueAsBytes(existingCard).length);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        assertThat(Flyway.configure().dataSource(dataSource).target("6").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        assertThat(Flyway.configure().dataSource(dataSource).target("7").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        jdbc.update("UPDATE site_appearance SET display_name='迁移前站名' WHERE id=1");
        assertThat(Flyway.configure().dataSource(dataSource).target("8").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        assertThat(Flyway.configure().dataSource(dataSource).target("9").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        jdbc.update("UPDATE plugin_catalog SET name_override='保留的运营名称',listed=FALSE WHERE type='link'");
        assertThat(Flyway.configure().dataSource(dataSource).target("10").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        jdbc.update("UPDATE site_settings SET registration_open = FALSE WHERE id = 1");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
                  AND table_name = 'site_settings' AND column_name = 'lan_origins'
                """, Long.class)).isOne();
        assertThat(Flyway.configure().dataSource(dataSource).target("14").load().migrate().migrationsExecuted).isEqualTo(4);
        // V15 已由图床分支发布。固定原校验和，防止后续分支复用版本或改写已执行脚本。
        assertThat(Flyway.configure().dataSource(dataSource).target("15").load().migrate().migrationsExecuted).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT checksum FROM flyway_schema_history
                WHERE version = '15' AND script = 'V15__add_media_storage.sql' AND success = 1
                """, Integer.class)).isEqualTo(-781385226);
        jdbc.update("UPDATE site_settings SET media_storage = JSON_OBJECT('backend', 'none'), publishing_workspace_id = ? WHERE id = 1", workspaceId);
        jdbc.update("UPDATE card_instances SET is_public = TRUE WHERE id = ?", existingCard.id());
        assertThat(get("/readyz").statusCode()).isEqualTo(503);
        assertThat(Flyway.configure().dataSource(dataSource).target("18").load().migrate().migrationsExecuted).isEqualTo(3);
        jdbc.update("UPDATE plugin_catalog SET listed=FALSE,default_style='world',name_override='跨时区',default_width=10 WHERE type='clock'");
        assertThat(DatabaseMigration.migrate(dataSource).migrationsExecuted).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plugin_catalog WHERE type LIKE 'clock.%' AND listed=FALSE AND default_width=10", Long.class)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT name_override FROM plugin_catalog WHERE type='clock.world'", String.class)).isEqualTo("跨时区");
        jdbc.update("UPDATE plugin_catalog SET listed=TRUE,default_width=NULL,name_override=NULL WHERE type LIKE 'clock.%'");
        assertThat(publishingWorkspace(jdbc)).isNotBlank().isNotEqualTo(workspaceId);
        assertThat(workspaces.findGuest().revision()).isZero();
        assertThat(jdbc.queryForObject("SELECT media_storage->>'$.backend' FROM site_settings WHERE id=1", String.class)).isEqualTo("none");
        jdbc.update("UPDATE site_settings SET media_storage=NULL WHERE id=1");
        assertThat(jdbc.queryForObject("SELECT is_public FROM card_instances WHERE id = ?", Boolean.class, existingCard.id())).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plugin_catalog WHERE type='link' AND listed=FALSE AND name_override='保留的运营名称'", Long.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM plugin_catalog WHERE type='search'", Long.class)).isOne();
        // V11 删除已停用的内网入口列，同一行上的注册开关保持原值。
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
                  AND table_name = 'site_settings' AND column_name = 'lan_origins'
                """, Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT registration_open FROM site_settings WHERE id = 1", Boolean.class)).isFalse();
        jdbc.update("UPDATE site_settings SET registration_open = TRUE WHERE id = 1");
        resetCatalog(jdbc);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_jobs", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT display_name FROM site_appearance WHERE id=1", String.class)).isEqualTo("迁移前站名");
        jdbc.update("UPDATE site_appearance SET display_name='webStation' WHERE id=1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT avatar_asset_id FROM user_profiles WHERE user_id = ?", String.class, userId)).isNull();
        assertThat(jdbc.queryForObject("SELECT title FROM card_instances WHERE id = ?", String.class, existingCard.id()))
                .isEqualTo("迁移前卡片");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM layout_items", Long.class)).isZero();
        assertThat(DatabaseMigration.migrate(dataSource).migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("LegacyMember");
        assertThat(jdbc.queryForObject("SELECT email FROM user_profiles WHERE user_id = ?", String.class, userId))
                .isEqualTo("legacy@example.test");
        assertThat(jdbc.queryForObject("SELECT revision FROM workspaces WHERE id = ? AND owner_user_id = ?",
                Long.class, workspaceId, userId)).isEqualTo(7L);
        Session retained = sessions.findById(retainedSessionId);
        assertThat(retained).isNotNull();
        assertThat(retained.<String>getAttribute("fixture")).isEqualTo("retained");
        assertThat(get("/readyz").statusCode()).isEqualTo(200);
    }

    @AfterAll
    void closeResources() throws IOException {
        client.close();
        try (var paths = Files.walk(STORAGE)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    @Test
    void standardizesEveryManagedTableAndColumnWithoutForeignKeys() {
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'flyway_schema_history' AND TABLE_COMMENT <> ''
                """, Long.class)).isEqualTo(15L);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'flyway_schema_history' AND COLUMN_COMMENT = ''
                """, Long.class)).isZero();
        assertThat(jdbc.queryForList("""
                SELECT COLUMN_NAME FROM information_schema.KEY_COLUMN_USAGE
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'flyway_schema_history' AND CONSTRAINT_NAME = 'PRIMARY'
                """, String.class)).containsExactlyElementsOf(java.util.Collections.nCopies(15, "id"));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE()
                """, Long.class)).isZero();
    }

    @Test
    void cleansExplicitlyDeletedSessionsAndRejectsStaleAttributesWithoutCascade() {
        var jdbc = new JdbcTemplate(dataSource);
        String sessionId = createSessionWithAttribute(sessions, "delete");
        String internalId = jdbc.queryForObject("SELECT PRIMARY_ID FROM SPRING_SESSION WHERE SESSION_ID = ?",
                String.class, sessionId);
        saveAttributeAfterDeletingSession(sessions, sessionId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SPRING_SESSION WHERE SESSION_ID = ?",
                Long.class, sessionId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SPRING_SESSION_ATTRIBUTES WHERE SESSION_PRIMARY_ID = ?",
                Long.class, internalId)).isZero();
    }

    @Test
    void cleansExpiredSessionsAndTheirAttributesWithoutCascade() {
        var jdbc = new JdbcTemplate(dataSource);
        String sessionId = createSessionWithAttribute(sessions, "expire");
        String internalId = jdbc.queryForObject("SELECT PRIMARY_ID FROM SPRING_SESSION WHERE SESSION_ID = ?",
                String.class, sessionId);
        jdbc.update("UPDATE SPRING_SESSION SET EXPIRY_TIME = 0 WHERE SESSION_ID = ?", sessionId);
        sessions.cleanUpExpiredSessions();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SPRING_SESSION WHERE SESSION_ID = ?",
                Long.class, sessionId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SPRING_SESSION_ATTRIBUTES WHERE SESSION_PRIMARY_ID = ?",
                Long.class, internalId)).isZero();
    }

    @Test
    void publishesOnlyAnUncachedGuestPayload() throws Exception {
        var response = get("/api/home?view=public");
        var payload = successData(response);
        assertThat(payload.path("view").stringValue()).isEqualTo("public");
        assertThat(payload.has("code")).isFalse();
        assertThat(response.body()).contains("\"view\":\"public\"", "\"mode\":\"wan\"", "\"columns\":24", "\"cards\":[]")
                .doesNotContain("password", "username", "workspaceId", "clientNetwork");
        assertThat(response.headers().firstValue("cache-control")).contains("no-store");
        assertThat(response.headers().firstValue("set-cookie")).isEmpty();
        assertThat(get("/api/site/public").body()).contains("\"registrationAvailable\":true");
        assertThat(get("/api/home?workspaceId=not-public").statusCode()).isEqualTo(400);
    }

    @Test
    void sendsTheClientNetworkOnlyToPersonalViewsAndIgnoresForwardedHeadersByDefault() throws Exception {
        var member = layoutOwner("NetworkScopeProbe");
        var expected = json.valueToTree(Map.of("mode", "auto", "clientNetwork", "unknown"));
        var personal = home(member);
        assertThat(personal.path("network")).isEqualTo(expected);
        assertThat(personal.path("viewer").path("username").stringValue()).isEqualTo(member.account().username());
        assertThat(layout(member).path("clientNetwork").stringValue()).isEqualTo("unknown");
        // 应用没有开启可信代理：即使请求带着转发头，也不据此判断访客网络。
        var forwarded = HttpRequest.newBuilder(uri("/api/home")).timeout(Duration.ofSeconds(8))
                .header("Cookie", member.cookie()).header("X-Forwarded-For", "192.168.1.20").GET().build();
        assertThat(successData(client.send(forwarded, HttpResponse.BodyHandlers.ofString())).path("network")).isEqualTo(expected);
        for (String cookie : new String[] { null, member.cookie() }) {
            var guest = api("GET", "/api/home?view=public", cookie, null, null);
            assertThat(successData(guest).path("network")).isEqualTo(json.valueToTree(Map.of("mode", "wan")));
            assertThat(guest.body()).doesNotContain("clientNetwork", "lanOrigins", "viewer");
            assertThat(guest.headers().firstValue("Cache-Control")).contains("no-store");
        }
        assertThat(get("/api/home").body()).doesNotContain("clientNetwork", "lanOrigins");
        assertThat(get("/api/site/public").body()).doesNotContain("clientNetwork", "lanOrigins");
        assertError(get("/api/me/layout"), 401, "UNAUTHENTICATED");
        assertError(api("GET", "/api/home?mode=lan", member.cookie(), null, null), 400, "INVALID_HOME_VIEW");
    }

    @Test
    void usesSameErrorEnvelopeForMvcSecurityAndRequestFirewall() throws Exception {
        assertError(get("/api/home?workspaceId=not-public"), 400, "INVALID_HOME_VIEW");
        assertError(get("/api/me/session"), 401, "UNAUTHENTICATED");
        assertError(api("POST", "/api/auth/login", null, null, "{}"), 403, "FORBIDDEN");
        assertError(get("/api/missing"), 404, "NOT_FOUND");
        assertError(get("/api/home;fixture=1"), 400, "INVALID_REQUEST");
        var health = get("/livez");
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(json.readTree(health.body()).path("status").stringValue()).isEqualTo("UP");
        assertThat(json.readTree(health.body()).has("data")).isFalse();
    }

    @Test
    void servesOnlyKnownSpaRoutesAndFingerprintedResources() throws Exception {
        for (String path : new String[] { "/", "/help", "/privacy", "/login", "/register", "/workspace", "/workspace/account", "/workspace/cards", "/workspace/layout", "/workspace/admin", "/workspace/admin/guest" }) {
            var response = get(path);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("cache-control")).contains("no-cache");
            assertThat(response.headers().firstValue("content-security-policy")).isPresent();
            assertThat(response.body()).contains("<div id=\"app\"");
        }
        var script = Pattern.compile("src=\"(/assets/[^\"]+\\.js)\"").matcher(get("/").body());
        assertThat(script.find()).isTrue();
        var asset = get(script.group(1));
        assertThat(asset.statusCode()).isEqualTo(200);
        assertThat(asset.headers().firstValue("cache-control").orElseThrow()).contains("public", "immutable");
        assertThat(get("/favicon.svg").statusCode()).isEqualTo(200);
        assertThat(get("/assets/missing.js").statusCode()).isEqualTo(404);

        var missing = get("/api/missing");
        assertThat(missing.statusCode()).isEqualTo(404);
        assertThat(missing.body()).contains("NOT_FOUND").doesNotContain("<html");
        assertThat(missing.body()).contains(missing.headers().firstValue("x-request-id").orElseThrow());
        assertThat(get("/api/me/profile").statusCode()).isEqualTo(401);
        assertThat(get("/api/admin/users").statusCode()).isEqualTo(401);
        // 未登记的页面地址：状态码仍是 404，但返回前端壳，由前端路由显示「页面不存在」。
        for (String path : new String[] {"/setup", "/workspace/not-a-page", "/a/b/c/", "/v1/settings"}) {
            var page = get(path);
            assertThat(page.statusCode()).isEqualTo(404);
            assertThat(page.headers().firstValue("content-type").orElseThrow()).startsWith("text/html");
            assertThat(page.headers().firstValue("cache-control").orElseThrow()).contains("no-cache");
            assertThat(page.headers().firstValue("content-security-policy")).isPresent();
            assertThat(page.body()).contains("<div id=\"app\"").doesNotContain("NOT_FOUND", "requestId");
        }
        var head = HttpRequest.newBuilder(uri("/setup")).method("HEAD", HttpRequest.BodyPublishers.noBody())
                .timeout(Duration.ofSeconds(5)).build();
        var headResponse = client.send(head, HttpResponse.BodyHandlers.ofString());
        assertThat(headResponse.statusCode()).isEqualTo(404);
        assertThat(headResponse.body()).isEmpty();
        // 登录用户访问未知页面同样得到前端壳，不再是 403。
        String password = "a disposable test password";
        createMember("PageShellMember", "ACTIVE", password);
        var signedIn = api("GET", "/setup", loggedInCookie("PageShellMember", password), null, null);
        assertThat(signedIn.statusCode()).isEqualTo(404);
        assertThat(signedIn.headers().firstValue("content-type").orElseThrow()).startsWith("text/html");
        // 像文件的地址按缺失资源处理，仍走统一的 JSON 错误；写请求仍先过 CSRF。
        for (String path : new String[] {"/docs/missing.js", "/robots.txt", "/assets/missing.js"}) {
            var missingFile = get(path);
            assertThat(missingFile.statusCode()).isEqualTo(404);
            assertThat(missingFile.headers().firstValue("content-type").orElseThrow()).startsWith("application/json");
            assertThat(missingFile.body()).contains("NOT_FOUND").doesNotContain("<div id=\"app\"");
        }
        var posted = api("POST", "/setup", null, null, null);
        assertThat(posted.statusCode()).isEqualTo(403);
        assertThat(posted.headers().firstValue("content-type").orElseThrow()).startsWith("application/json");
        var post = HttpRequest.newBuilder(uri("/api/auth/register"))
                .POST(HttpRequest.BodyPublishers.noBody()).timeout(Duration.ofSeconds(5)).build();
        assertThat(client.send(post, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
    }

    @Test
    void keepsTimestampsInUtcRegardlessOfJvmTimeZone() throws Exception {
        // 驱动在建立连接时决定换算时区：先把 JVM 换成东八区并清空连接池，让新连接在非 UTC 的 JVM 时区下建立。
        // 时间列全部由 MySQL 的 CURRENT_TIMESTAMP 写入，Java 只读取；这里读取的路径与站点管理接口相同。
        var pool = (HikariDataSource) dataSource;
        assertThat(pool.getDataSourceProperties()).containsEntry("connectionTimeZone", "UTC")
                .containsEntry("forceConnectionTimeZoneToSession", "true");
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
            pool.getHikariPoolMXBean().softEvictConnections();
            var jdbc = new JdbcTemplate(dataSource);
            // 会话时区由驱动设为 UTC 偏移量，不依赖数据库服务器的默认时区和时区表。
            assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+00:00");

            var member = createMember("TimeZoneProbe", "ACTIVE", "a disposable test password");
            Instant createdAt = adminMapper.users("timezoneprobe", 5, 0).getFirst().createdAt();
            assertThat(Duration.between(createdAt, Instant.now()).abs()).isLessThan(Duration.ofMinutes(5));
            assertThat(jdbc.queryForObject("SELECT created_at FROM users WHERE id = ?", Timestamp.class, member.id())
                    .toInstant()).isEqualTo(createdAt);
            // 库里存的确实是正确的时刻：由 SQL 的 CURRENT_TIMESTAMP 写入的值与 UTC 时间一致。
            assertThat(jdbc.queryForObject("SELECT ABS(TIMESTAMPDIFF(SECOND, created_at, UTC_TIMESTAMP(6))) FROM users WHERE id = ?",
                    Long.class, member.id())).isLessThan(300L);
        } finally {
            TimeZone.setDefault(previous);
            pool.getHikariPoolMXBean().softEvictConnections();
        }
    }

    @Test
    void rollsBackMybatisPlusInsertsAcrossBothTables() {
        String userId = UUID.randomUUID().toString();
        String workspaceId = UUID.randomUUID().toString();
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> {
            users.insert(UserRow.firstAdministrator(userId, "RollbackCase", "rollbackcase", "test-placeholder"));
            workspaces.insert(new WorkspaceRow(workspaceId, userId));
            assertThat(users.selectById(userId)).isNotNull();
            assertThat(workspaces.selectById(workspaceId)).isNotNull();
            status.setRollbackOnly();
        });
        assertThat(users.selectById(userId)).isNull();
        assertThat(workspaces.selectById(workspaceId)).isNull();
    }

    @Test
    void initializesJustOneAdministratorAndAssignsItsWorkspaceEvenConcurrently() throws Exception {
        String password = "a disposable test password";
        String hash = AccountCredentials.passwordEncoder().encode(password);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> initializeAfter(start, "Station_A", hash));
            var b = executor.submit(() -> initializeAfter(start, "Station_B", hash));
            start.countDown();
            assertThat(a.get(10, TimeUnit.SECONDS)).isNotEqualTo(b.get(10, TimeUnit.SECONDS));
        }
        var admins = users.selectList(Wrappers.<UserRow>lambdaQuery().eq(UserRow::getRole, "ADMIN"));
        assertThat(admins).hasSize(1);
        UserRow admin = admins.getFirst();
        assertThat(admin.getStatus()).isEqualTo("ACTIVE");
        assertThat(AccountCredentials.passwordEncoder().matches(password, admin.getPasswordHash())).isTrue();
        var workspace = workspaces.selectOne(Wrappers.<WorkspaceRow>lambdaQuery().eq(WorkspaceRow::getOwnerUserId, admin.getId()));
        assertThat(workspace).isNotNull();
        assertThat(new JdbcTemplate(dataSource).queryForObject(
                "SELECT publishing_workspace_id FROM site_settings WHERE id = 1", String.class))
                .isEqualTo(workspaces.findGuest().id()).isNotEqualTo(workspace.getId());
        verifyAdministratorWebSession(admin, password);
        verifySiteManagement(admin, password);
        verifyMediaStorage(admin, password);
    }

    /** 图床全生命周期：配置脱敏、探测、上传进远端、代理读取、切回本地、远端回收与审计；挂在管理员初始化之后按序执行。 */
    private void verifyMediaStorage(UserRow adminUser, String password) throws Exception {
        String adminCookie = loggedInCookie(adminUser.getUsername(), password);
        String adminToken = csrf(adminCookie).token();
        var member = layoutOwner("StorageMemberProbe");
        var jdbc = new JdbcTemplate(dataSource);
        String workspaceId = jdbc.queryForObject("SELECT id FROM workspaces WHERE owner_user_id = ?", String.class, adminUser.getId());
        // 图床用本地回环假 WebDAV 服务，不依赖任何外部账号。
        var objects = new java.util.concurrent.ConcurrentHashMap<String, byte[]>();
        var deleted = new ArrayList<String>();
        var davServer = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        String expectedAuth = "Basic " + Base64.getEncoder().encodeToString("davuser:davpass".getBytes(StandardCharsets.UTF_8));
        davServer.createContext("/", exchange -> {
            try {
                if (!expectedAuth.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                String path = exchange.getRequestURI().getPath();
                switch (exchange.getRequestMethod()) {
                    case "MKCOL" -> exchange.sendResponseHeaders(405, -1);
                    case "PUT" -> {
                        objects.put(path, exchange.getRequestBody().readAllBytes());
                        exchange.sendResponseHeaders(201, -1);
                    }
                    case "GET" -> {
                        byte[] bytes = objects.get(path);
                        if (bytes == null) { exchange.sendResponseHeaders(404, -1); return; }
                        exchange.sendResponseHeaders(200, bytes.length);
                        try (var out = exchange.getResponseBody()) { out.write(bytes); }
                    }
                    case "DELETE" -> {
                        objects.remove(path);
                        deleted.add(path);
                        exchange.sendResponseHeaders(204, -1);
                    }
                    default -> exchange.sendResponseHeaders(405, -1);
                }
            } catch (IOException ignored) {
                // 网络中断不影响断言。
            }
        });
        davServer.start();
        String dav = "http://127.0.0.1:" + davServer.getAddress().getPort() + "/dav";
        try {
            var config = Map.of("mediaStorage", Map.of("backend", "webdav",
                    "webdav", Map.of("baseUrl", dav, "username", "davuser", "password", "davpass")));
            var save = api("PATCH", "/api/admin/site", adminCookie, adminToken, json.writeValueAsString(config));
            assertThat(save.statusCode()).isEqualTo(200);
            // 响应整体脱敏：只见 passwordSet 布尔值，见不到密钥明文。
            assertThat(save.body()).contains("\"backend\":\"webdav\"", "\"passwordSet\":true").doesNotContain("davpass");
            var view = successData(api("GET", "/api/admin/site", adminCookie, null, null)).path("mediaStorage");
            assertThat(view.path("backend").stringValue()).isEqualTo("webdav");
            assertThat(view.toString()).doesNotContain("davpass").contains("\"passwordSet\":true");

            // 管理页提交的是不含 xxxSet 标记的可写草稿：密钥缺省沿用已存值，put→get→delete 回环成功。
            var draft = json.createObjectNode().put("backend", "webdav");
            draft.putObject("webdav").put("baseUrl", dav).put("username", "davuser");
            var probeBody = json.writeValueAsString(Map.of("mediaStorage", draft));
            assertThat(successData(api("POST", "/api/admin/media-storage/test", adminCookie, adminToken, probeBody))
                    .path("ok").asBoolean()).isTrue();

            // 新上传进图床：本地盘无文件，登记为 webdav，假服务收到带认证的 PUT。
            byte[] png = ImageFixture.raster("png", 24, 24);
            var upload = postImage(adminCookie, adminToken, "avatar", "image/png", HttpRequest.BodyPublishers.ofByteArray(png));
            assertThat(upload.statusCode()).as(upload.body()).isEqualTo(201);
            String id = successData(upload).path("id").stringValue();
            assertThat(successData(upload).path("url").stringValue()).isEqualTo("/api/assets/" + id);
            assertThat(mediaFile(id)).doesNotExist();
            assertThat(jdbc.queryForObject("SELECT storage_type FROM media_assets WHERE id = ?", String.class, id))
                    .isEqualTo("webdav");
            String key = "/dav/media/" + id.charAt(0) + "/" + id + ".png";
            assertThat(objects).containsKey(key);

            // 绑定后经本站代理读取：字节与图床里存放的消毒产物一致，而非原始上传内容。
            saveAvatar(new CardOwner(new AccountFixture(adminUser.getId(), workspaceId, adminUser.getUsername()),
                    adminCookie, adminToken), id, null);
            HttpResponse<byte[]> served = client.send(HttpRequest.newBuilder(uri("/api/assets/" + id))
                    .header("Cookie", adminCookie).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(served.statusCode()).isEqualTo(200);
            assertThat(served.body()).isEqualTo(objects.get(key));

            // 普通账号不能改站点配置或探测图床。
            assertThat(api("PATCH", "/api/admin/site", member.cookie(), member.token(), "{\"mediaStorage\":{\"backend\":\"none\"}}")
                    .statusCode()).isEqualTo(403);
            assertThat(api("POST", "/api/admin/media-storage/test", member.cookie(), member.token(), probeBody).statusCode())
                    .isEqualTo(403);

            // 切回本地但保留 webdav 分节：新图落本地盘，旧远端图仍按登记位置可读。
            var localSave = api("PATCH", "/api/admin/site", adminCookie, adminToken, json.writeValueAsString(Map.of("mediaStorage",
                    Map.of("backend", "none", "webdav", Map.of("baseUrl", dav, "username", "davuser", "password", "davpass")))));
            assertThat(localSave.statusCode()).isEqualTo(200);
            var localUpload = postImage(adminCookie, adminToken, "card_icon", "image/png",
                    HttpRequest.BodyPublishers.ofByteArray(ImageFixture.raster("png", 24, 24)));
            String localId = successData(localUpload).path("id").stringValue();
            assertThat(jdbc.queryForObject("SELECT storage_type FROM media_assets WHERE id = ?", String.class, localId))
                    .isEqualTo("local");
            assertThat(mediaFile(localId)).exists();
            assertThat(client.send(HttpRequest.newBuilder(uri("/api/assets/" + id)).header("Cookie", adminCookie)
                    .GET().build(), HttpResponse.BodyHandlers.ofByteArray()).statusCode()).isEqualTo(200);

            // 回收：先解除头像引用（旧头像随之置 RETIRED 且立即过期），扫描后登记与远端对象都被清理。
            saveAvatar(new CardOwner(new AccountFixture(adminUser.getId(), workspaceId, adminUser.getUsername()),
                    adminCookie, adminToken), null, null);
            mediaCleanup.sweep();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets WHERE id = ?", Long.class, id)).isZero();
            assertThat(objects).doesNotContainKey(key);
            assertThat(deleted).contains(key);

            // 非法配置与白名单外字段被拒（分节内报 MEDIA_STORAGE_INVALID，顶层报 INVALID_REQUEST）；审计只记动作码，不落配置内容。
            assertError(api("PATCH", "/api/admin/site", adminCookie, adminToken,
                    json.writeValueAsString(Map.of("mediaStorage", Map.of("backend", "s3")))), 400, "MEDIA_STORAGE_INVALID");
            assertError(api("PATCH", "/api/admin/site", adminCookie, adminToken,
                    "{\"mediaStorage\":{\"backend\":\"none\",\"webdav\":{},\"hack\":1}}"), 400, "MEDIA_STORAGE_INVALID");
            assertError(api("PATCH", "/api/admin/site", adminCookie, adminToken,
                    "{\"registrationOpen\":false,\"mediaStorage\":{\"backend\":\"none\"},\"hack\":1}"), 400, "INVALID_REQUEST");
            var audit = api("GET", "/api/admin/audit?size=100", adminCookie, null, null);
            assertThat(audit.body()).contains("MEDIA_STORAGE_UPDATE").doesNotContain("davpass");
        } finally {
            // 断言失败时进程内缓存可能仍指向已关闭的假服务：显式切回本地，让提交后的缓存复位再清库。
            api("PATCH", "/api/admin/site", adminCookie, adminToken, "{\"mediaStorage\":{\"backend\":\"none\"}}");
            jdbc.update("UPDATE site_settings SET media_storage = NULL WHERE id = 1");
            jdbc.update("DELETE FROM media_assets WHERE workspace_id IN (?, ?)",
                    workspaceId, member.account().workspaceId());
            jdbc.update("DELETE FROM workspaces WHERE owner_user_id = ?", member.account().id());
            jdbc.update("DELETE FROM users WHERE id = ?", member.account().id());
            davServer.stop(0);
        }
    }

    @Test
    void rejectsMissingCsrfWithoutCreatingAnAnonymousSession() throws Exception {
        String credentials = credentials("AnyAccount", "a disposable test password");
        var missing = api("POST", "/api/auth/login", null, null, credentials);
        assertThat(missing.statusCode()).isEqualTo(403);
        assertThat(sessionCookie(missing)).isNull();
        var unsolicited = api("POST", "/api/auth/login", null, "not-issued-by-server", credentials);
        assertThat(unsolicited.statusCode()).isEqualTo(403);
        assertThat(sessionCookie(unsolicited)).isNull();
        var issued = csrf(null);
        assertThat(api("POST", "/api/auth/login", issued.cookie(), "incorrect-csrf", credentials).statusCode()).isEqualTo(403);
        assertThat(get("/api/me/session").statusCode()).isEqualTo(401);
    }

    @Test
    void rejectsUnknownDisabledAndWrongPasswordWithTheSameResponse() throws Exception {
        String password = "correct test password";
        createMember("LoginActive", "ACTIVE", password);
        createMember("LoginDisabled", "DISABLED", password);
        var before = csrf(null);
        for (String[] attempt : new String[][] { {"LoginActive", "wrong test password"},
                {"LoginDisabled", password}, {"LoginUnknown", password} }) {
            var response = api("POST", "/api/auth/login", before.cookie(), before.token(), credentials(attempt[0], attempt[1]));
            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(response.body()).contains("INVALID_CREDENTIALS", "用户名或密码错误。")
                    .doesNotContain(attempt[0], attempt[1]);
            assertThat(api("GET", "/api/me/session", before.cookie(), null, null).statusCode()).isEqualTo(401);
        }
    }

    @Test
    void boundsLoginBodyAndRejectsClientSelectedWorkspace() throws Exception {
        var before = csrf(null);
        var oversized = api("POST", "/api/auth/login", before.cookie(), before.token(), credentials("Example", "x".repeat(5000)));
        assertThat(oversized.statusCode()).isEqualTo(413);
        var malformed = api("POST", "/api/auth/login", before.cookie(), before.token(), "{");
        assertThat(malformed.statusCode()).isEqualTo(400);
        var externalWorkspace = api("POST", "/api/auth/login", before.cookie(), before.token(),
                json.writeValueAsString(Map.of("username", "Example", "password", "a disposable test password", "workspaceId", "other")));
        assertThat(externalWorkspace.statusCode()).isEqualTo(400);
    }

    @Test
    void derivesOwnWorkspaceAndInvalidatesSessionsAfterStatusOrEpochChange() throws Exception {
        String password = "a disposable test password";
        var a = createMember("SessionAlpha", "ACTIVE", password);
        var b = createMember("SessionBeta", "ACTIVE", password);
        String aCookie = loggedInCookie(a.username(), password);
        String bCookie = loggedInCookie(b.username(), password);
        assertThat(identities.findActiveIdentity(a.id(), 0).workspaceId()).isEqualTo(a.workspaceId());
        assertThat(identities.findActiveIdentity(b.id(), 0).workspaceId()).isEqualTo(b.workspaceId());
        assertThat(viewer(aCookie)).isEqualTo(a.username());
        assertThat(viewer(bCookie)).isEqualTo(b.username());
        assertThat(api("GET", "/api/admin/users", aCookie, null, null).statusCode()).isEqualTo(403);

        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE users SET session_epoch = session_epoch + 1 WHERE id = ?", a.id());
        assertThat(api("GET", "/api/me/session", aCookie, null, null).statusCode()).isEqualTo(401);
        assertThat(api("GET", "/api/home", aCookie, null, null).body()).contains("\"view\":\"public\"").doesNotContain(a.username());
        assertThat(viewer(bCookie)).isEqualTo(b.username());

        jdbc.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", b.id());
        assertThat(api("GET", "/api/me/session", bCookie, null, null).statusCode()).isEqualTo(401);
        jdbc.update("UPDATE users SET status = 'ACTIVE' WHERE id = ?", b.id());
        assertThat(api("GET", "/api/me/session", bCookie, null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void expiredJdbcSessionsCannotReadPrivateEndpoints() throws Exception {
        String password = "a disposable test password";
        var account = createMember("ExpiringUser", "ACTIVE", password);
        String cookie = loggedInCookie(account.username(), password);
        String sessionId = new String(Base64.getDecoder().decode(cookie.substring("SESSION=".length())), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(new JdbcTemplate(dataSource).update("UPDATE SPRING_SESSION SET EXPIRY_TIME = 0, LAST_ACCESS_TIME = 0 WHERE SESSION_ID = ?",
                sessionId)).isEqualTo(1);
        assertThat(api("GET", "/api/me/session", cookie, null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void limitsLoginAttemptsForTheNormalizedAccount() throws Exception {
        var before = csrf(null);
        for (int attempt = 0; attempt < 6; attempt++) {
            String name = attempt % 2 == 0 ? "BurstFixture" : "burstfixture";
            assertThat(api("POST", "/api/auth/login", before.cookie(), before.token(), credentials(name, "a disposable test password")).statusCode())
                    .isEqualTo(401);
        }
        var limited = api("POST", "/api/auth/login", before.cookie(), before.token(), credentials(" BURSTFIXTURE ", "a disposable test password"));
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.body()).contains("RATE_LIMITED");
        assertThat(limited.headers().firstValueAsLong("Retry-After").orElseThrow()).isPositive();
    }

    @Test
    void registersOrdinaryAccountsAndCreatesAnIndependentWorkspaceForEach() throws Exception {
        String password = "  account fixture password  ";
        var a = register("  SignupAlpha  ", password, csrf(null));
        var b = register("SignupBeta", password, csrf(null));
        assertThat(a.statusCode()).isEqualTo(201);
        assertThat(b.statusCode()).isEqualTo(201);
        assertThat(successData(a).isNull()).isTrue();
        assertThat(successData(b).isNull()).isTrue();
        assertThat(sessionCookie(a)).isNull();
        var jdbc = new JdbcTemplate(dataSource);
        var account = jdbc.queryForMap("SELECT id, username, role FROM users WHERE username_key = 'signupalpha'");
        assertThat(account.get("username")).isEqualTo("SignupAlpha");
        assertThat(account.get("role")).isEqualTo("MEMBER");
        var ids = jdbc.queryForList("""
                SELECT w.id FROM workspaces w JOIN users u ON u.id=w.owner_user_id
                WHERE u.username_key IN ('signupalpha','signupbeta')
                """, String.class);
        assertThat(ids).hasSize(2).doesNotHaveDuplicates();
        String aCookie = loggedInCookie("SIGNUPALPHA", password);
        String bCookie = loggedInCookie("signupbeta", password);
        assertThat(viewer(aCookie)).isEqualTo("SignupAlpha");
        assertThat(viewer(bCookie)).isEqualTo("SignupBeta");
        assertThat(api("GET", "/api/admin/users", aCookie, null, null).statusCode()).isEqualTo(403);
        var profile = successData(api("GET", "/api/me/profile", aCookie, null, null));
        assertThat(profile.path("email").isNull()).isTrue();
        assertThat(profile.path("phone").isNull()).isTrue();
    }

    @Test
    void closedRegistrationBlocksNewAccountsButDoesNotBlockLogin() throws Exception {
        String password = "a disposable test password";
        createMember("ExistingBeforePause", "ACTIVE", password);
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE site_settings SET registration_open = FALSE WHERE id = 1");
        try {
            assertThat(successData(get("/api/site/public")).path("registrationAvailable").asBoolean()).isFalse();
            var response = register("PausedSignup", password, csrf(null));
            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(response.body()).contains("REGISTRATION_CLOSED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username_key='pausedsignup'", Long.class)).isZero();
            assertThat(viewer(loggedInCookie("ExistingBeforePause", password))).isEqualTo("ExistingBeforePause");
        } finally {
            jdbc.update("UPDATE site_settings SET registration_open = TRUE WHERE id = 1");
        }
    }

    @Test
    void concurrentCaseVariantsCanCreateOnlyOneSignupAndWorkspace() throws Exception {
        var first = csrf(null);
        var second = csrf(null);
        String password = "a disposable test password";
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> { start.await(); return register("SignupRace", password, first).statusCode(); });
            var b = executor.submit(() -> { start.await(); return register("signuPrAcE", password, second).statusCode(); });
            start.countDown();
            assertThat(java.util.List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 409);
        }
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username_key='signuprace'", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM workspaces w JOIN users u ON u.id=w.owner_user_id WHERE u.username_key='signuprace'
                """, Long.class)).isEqualTo(1);
    }

    @Test
    void rollsBackSignupWhenWorkspaceInsertionFails() throws Exception {
        var jdbc = new JdbcTemplate(dataSource);
        // 在隔离库临时注入失败，确认真实注册入口不会留下半开通账号。
        jdbc.execute("""
                CREATE TRIGGER reject_workspace_fixture BEFORE INSERT ON workspaces FOR EACH ROW
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'fixture workspace unavailable'
                """);
        try {
            var response = register("RollbackSignup", "a disposable test password", csrf(null));
            assertThat(response.statusCode()).isEqualTo(503);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE username_key='rollbacksignup'", Long.class)).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER reject_workspace_fixture");
        }
    }

    @Test
    void registrationChecksCsrfAndRejectsUnexpectedFieldsAndBadPasswords() throws Exception {
        var csrf = csrf(null);
        String password = "a disposable test password";
        String valid = json.writeValueAsString(Map.of("username", "NoCsrfSignup", "password", password, "confirmPassword", password));
        assertThat(api("POST", "/api/auth/register", csrf.cookie(), null, valid).statusCode()).isEqualTo(403);
        var elevated = api("POST", "/api/auth/register", csrf.cookie(), csrf.token(),
                json.writeValueAsString(Map.of("username", "RoleSignup", "password", password, "confirmPassword", password, "role", "ADMIN")));
        assertThat(elevated.statusCode()).isEqualTo(400);
        var mismatch = api("POST", "/api/auth/register", csrf.cookie(), csrf.token(),
                json.writeValueAsString(Map.of("username", "MismatchSignup", "password", password, "confirmPassword", "different password")));
        assertThat(mismatch.statusCode()).isEqualTo(400);
        assertThat(mismatch.body()).contains("PASSWORD_MISMATCH");
        var shortPassword = register("ShortSignup", "short", csrf);
        assertThat(shortPassword.statusCode()).isEqualTo(400);
        assertThat(shortPassword.body()).contains("INVALID_PASSWORD");
    }

    @Test
    void profilesArePrivateAndAllowPartialUpdatesAndClearingContacts() throws Exception {
        String password = "a disposable test password";
        var a = createMember("ProfileAlpha", "ACTIVE", password);
        var b = createMember("ProfileBeta", "ACTIVE", password);
        String aCookie = loggedInCookie(a.username(), password);
        String bCookie = loggedInCookie(b.username(), password);
        var token = csrf(aCookie);
        String email = "alpha@example.test";
        String number = "+86 138-0013-8000";
        assertThat(api("GET", "/api/me/profile", null, null, null).statusCode()).isEqualTo(401);
        assertThat(api("PATCH", "/api/me/profile", bCookie, null, "{\"email\":\"beta@example.test\"}").statusCode()).isEqualTo(403);
        var saved = api("PATCH", "/api/me/profile", aCookie, token.token(),
                json.writeValueAsString(Map.of("email", " " + email + " ", "phone", number)));
        assertThat(saved.statusCode()).isEqualTo(200);
        assertThat(saved.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(saved.body()).contains(email, number).doesNotContain(a.id(), "password");
        assertThat(api("GET", "/api/me/profile", aCookie, null, null).body()).contains(email, number);
        var attemptedReadAsA = api("GET", "/api/me/profile?userId=" + a.id(), bCookie, null, null);
        assertThat(attemptedReadAsA.statusCode()).isEqualTo(200);
        assertThat(attemptedReadAsA.body()).contains(b.username()).doesNotContain(email, number, a.username());
        var tokenB = csrf(bCookie);
        assertThat(api("PATCH", "/api/me/profile", bCookie, tokenB.token(),
                json.writeValueAsString(Map.of("userId", a.id(), "email", "other@example.test"))).statusCode()).isEqualTo(400);
        assertThat(api("PATCH", "/api/me/profile", aCookie, token.token(), "{\"email\":\"invalid\"}").statusCode()).isEqualTo(400);
        assertThat(api("GET", "/api/home", aCookie, null, null).body()).doesNotContain(email, number);
        assertThat(get("/api/site/public").body()).doesNotContain(email, number);
        assertThat(api("GET", "/api/me/profile", aCookie, null, null).body()).contains(email);

        var partial = api("PATCH", "/api/me/profile", aCookie, token.token(), "{\"email\":null}");
        assertThat(partial.statusCode()).isEqualTo(200);
        assertThat(successData(partial).path("email").isNull()).isTrue();
        assertThat(partial.body()).contains(number);
        var cleared = api("PATCH", "/api/me/profile", aCookie, token.token(), "{\"phone\":\"   \"}");
        assertThat(cleared.statusCode()).isEqualTo(200);
        var current = successData(api("GET", "/api/me/profile", aCookie, null, null));
        assertThat(current.path("phone").isNull()).isTrue();
        assertThat(current.path("email").isNull()).isTrue();
    }

    @Test
    void passwordChangeRequiresCurrentPasswordAndRenewsOnlyTheCurrentSession() throws Exception {
        String oldPassword = "  a disposable old password  ";
        String newPassword = "  a disposable new password  ";
        var account = createMember("PasswordFixture", "ACTIVE", oldPassword);
        String current = loggedInCookie(account.username(), oldPassword);
        String other = loggedInCookie(account.username(), oldPassword);
        var currentCsrf = csrf(current);
        var otherCsrf = csrf(other);
        assertThat(successData(api("GET", "/api/auth/csrf", current, null, null)).path("viewer").path("username").stringValue())
                .isEqualTo(account.username());
        var wrong = api("POST", "/api/me/password", current, currentCsrf.token(), passwordChange("a wrong old password", newPassword));
        assertThat(wrong.statusCode()).isEqualTo(400);
        assertThat(wrong.body()).contains("INVALID_CURRENT_PASSWORD");
        assertThat(viewer(other)).isEqualTo(account.username());
        var changed = api("POST", "/api/me/password", current, currentCsrf.token(), passwordChange(oldPassword, newPassword));
        assertThat(changed.statusCode()).isEqualTo(204);
        String renewed = sessionCookie(changed);
        assertThat(renewed).isNotNull().isNotEqualTo(current);
        assertThat(viewer(renewed)).isEqualTo(account.username());
        assertThat(api("GET", "/api/me/session", current, null, null).statusCode()).isEqualTo(401);
        var oldWrite = api("PATCH", "/api/me/profile", other, otherCsrf.token(), "{\"email\":\"former@example.test\"}");
        assertThat(oldWrite.statusCode()).isIn(401, 403);
        assertThat(api("GET", "/api/me/session", other, null, null).statusCode()).isEqualTo(401);
        var prelogin = csrf(null);
        assertThat(api("POST", "/api/auth/login", prelogin.cookie(), prelogin.token(), credentials(account.username(), oldPassword)).statusCode())
                .isEqualTo(401);
        assertThat(viewer(loggedInCookie(account.username(), newPassword))).isEqualTo(account.username());
        assertThat(new JdbcTemplate(dataSource).queryForObject("SELECT session_epoch FROM users WHERE id = ?", Long.class, account.id()))
                .isEqualTo(1L);
    }

    @Test
    void managementReadsAndWritesRequireTheAdministratorRole() throws Exception {
        String password = "a disposable test password";
        var member = createMember("OrdinaryManageProbe", "ACTIVE", password);
        String cookie = loggedInCookie(member.username(), password);
        var info = successData(api("GET", "/api/me/session", cookie, null, null));
        assertThat(info.path("canManageSite").asBoolean()).isFalse();
        var token = csrf(cookie);
        for (String path : new String[] { "/api/admin/site", "/api/admin/users", "/api/admin/audit" }) {
            assertThat(get(path).statusCode()).isEqualTo(401);
            assertThat(api("GET", path, cookie, null, null).statusCode()).isEqualTo(403);
        }
        assertThat(api("PATCH", "/api/admin/site", cookie, token.token(), "{\"registrationOpen\":false}").statusCode())
                .isEqualTo(403);
        assertThat(api("PUT", "/api/admin/users/" + member.id() + "/status", cookie, token.token(), "{\"status\":\"DISABLED\"}").statusCode())
                .isEqualTo(403);
        assertThat(api("POST", "/api/admin/users/" + member.id() + "/revoke-sessions", cookie, token.token(), null).statusCode())
                .isEqualTo(403);
        assertThat(viewer(cookie)).isEqualTo(member.username());
    }

    @Test
    void sharesTemplatesButScopesSearchDetailsAndAllWritesToTheOwner() throws Exception {
        var a = cardOwner("CardOwnerA");
        var b = cardOwner("CardOwnerB");
        var templates = successData(api("GET", "/api/me/plugins", a.cookie(), null, null));
        assertThat(templates).isEqualTo(successData(api("GET", "/api/me/plugins", b.cookie(), null, null)));
        assertThat(templates.size()).isEqualTo(20);
        JsonNode linkTemplate = null;
        for (JsonNode template : templates) {
            if ("link".equals(template.path("type").stringValue())) linkTemplate = template;
        }
        assertThat(linkTemplate).isNotNull();
        assertThat(linkTemplate.path("defaultStyle").stringValue()).isEqualTo("light");
        assertThat(linkTemplate.path("defaultSize").path("w").asInt()).isEqualTo(6);

        String lan = "http://nas.home.test:8080/相册?q=a%20b#本地";
        var first = createLink(a, 0, "  家庭相册%_😀  ", null, Map.of("lanUrl", " " + lan + " ", "wanUrl", "https://example.test/photos"));
        var second = createLink(a, 1, "家庭相册普通", "dark", Map.of("wanUrl", "https://example.test/two"));
        var other = createLink(b, 0, "家庭相册%_乙", "soft", Map.of("wanUrl", "https://other.test/"));
        String firstId = first.path("id").stringValue();
        String secondId = second.path("id").stringValue();
        String otherId = other.path("id").stringValue();
        assertThat(first.path("title").stringValue()).isEqualTo("家庭相册%_😀");
        assertThat(first.path("style").stringValue()).isEqualTo("light");
        assertThat(first.path("isPublic").asBoolean()).isFalse();
        assertThat(first.path("configVersion").asInt()).isOne();
        assertThat(first.path("config").path("lanUrl").stringValue()).isEqualTo(lan);

        String search = "/api/me/cards?type=link&q=" + URLEncoder.encode("家庭相册%_", StandardCharsets.UTF_8);
        var aResult = api("GET", search, a.cookie(), null, null);
        var aList = successData(aResult);
        assertThat(aResult.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(aList.path("viewer").path("username").stringValue()).isEqualTo("CardOwnerA");
        assertThat(aList.path("revision").asLong()).isEqualTo(2);
        assertThat(aList.path("items").size()).isOne();
        var aItem = aList.path("items").get(0);
        assertThat(aItem.path("id").stringValue()).isEqualTo(firstId);
        // 摘要向本人展示内外网地址供数据管理页使用；不夹带整份配置，计数覆盖全部卡片而不受筛选影响。
        assertThat(aItem.path("lanUrl").stringValue()).isEqualTo(lan);
        assertThat(aItem.path("wanUrl").stringValue()).isEqualTo("https://example.test/photos");
        assertThat(aItem.path("placed").asBoolean()).isFalse();
        assertThat(aItem.has("config")).isFalse();
        assertThat(aList.path("counts").path("total").asLong()).isEqualTo(2);
        assertThat(aList.path("counts").path("placed").asLong()).isZero();
        assertThat(aResult.body()).doesNotContain("workspaceId", "\"config\"", secondId, otherId, "example.test/two", "other.test");
        var bResult = api("GET", search, b.cookie(), null, null);
        var bList = successData(bResult);
        assertThat(bList.path("items").size()).isOne();
        var bItem = bList.path("items").get(0);
        assertThat(bItem.path("id").stringValue()).isEqualTo(otherId);
        assertThat(bItem.path("wanUrl").stringValue()).isEqualTo("https://other.test/");
        assertThat(bItem.path("lanUrl").isMissingNode() || bItem.path("lanUrl").isNull()).isTrue();
        assertThat(bList.path("counts").path("total").asLong()).isOne();
        assertThat(bResult.body()).doesNotContain(firstId, secondId, "example.test/photos", "example.test/two");
        assertThat(bList.toString()).doesNotContain(lan);

        String firstPath = "/api/me/cards/" + firstId;
        assertThat(successData(api("GET", firstPath, a.cookie(), null, null)).path("card")).isEqualTo(first);
        assertError(api("GET", firstPath, b.cookie(), null, null), 404, "CARD_NOT_FOUND");
        assertError(api("PATCH", firstPath, b.cookie(), b.token(), "{\"baseRevision\":0,\"title\":\"Not mine\"}"), 404, "CARD_NOT_FOUND");
        assertError(api("DELETE", firstPath + "?baseRevision=0", b.cookie(), b.token(), null), 404, "CARD_NOT_FOUND");
        assertError(api("GET", "/api/me/cards/" + UUID.randomUUID(), a.cookie(), null, null), 404, "CARD_NOT_FOUND");

        var changed = successData(api("PATCH", firstPath, a.cookie(), a.token(), "{\"baseRevision\":2,\"title\":\"已改名\",\"style\":\"soft\"}"));
        assertThat(changed.path("revision").asLong()).isEqualTo(3);
        assertThat(changed.path("card").path("config")).isEqualTo(first.path("config"));
        assertThat(changed.path("card").path("style").stringValue()).isEqualTo("soft");
        var replaced = successData(api("PATCH", firstPath, a.cookie(), a.token(),
                "{\"baseRevision\":3,\"config\":{\"wanUrl\":\"https://example.test/new\"}}"));
        assertThat(replaced.path("revision").asLong()).isEqualTo(4);
        assertThat(replaced.path("card").path("config").has("lanUrl")).isFalse();
        assertThat(successData(api("GET", firstPath, a.cookie(), null, null)).path("card")).isEqualTo(replaced.path("card"));
        assertThat(successData(api("GET", "/api/me/cards/" + secondId, a.cookie(), null, null)).path("card")).isEqualTo(second);

        for (String cookie : new String[] { null, a.cookie(), b.cookie() }) {
            var home = api("GET", "/api/home", cookie, null, null);
            assertThat(successData(home).path("cards").size()).isZero();
            assertThat(home.body()).doesNotContain(firstId, secondId, otherId, lan);
        }
        assertError(api("DELETE", firstPath + "?baseRevision=3", a.cookie(), a.token(), null), 409, "REVISION_CONFLICT");
        var deleted = api("DELETE", firstPath + "?baseRevision=4", a.cookie(), a.token(), null);
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(deleted.body()).isEmpty();
        assertError(api("GET", firstPath, a.cookie(), null, null), 404, "CARD_NOT_FOUND");
        var remaining = successData(api("GET", "/api/me/cards", a.cookie(), null, null));
        assertThat(remaining.path("revision").asLong()).isEqualTo(5);
        assertThat(remaining.path("items").size()).isOne();
        assertThat(remaining.path("items").get(0).path("id").stringValue()).isEqualTo(secondId);
        // 资料被替换后地址随之更新（不再配置内网地址），删除卡片后计数同步减少。
        var remainingItem = remaining.path("items").get(0);
        assertThat(remainingItem.path("lanUrl").isMissingNode() || remainingItem.path("lanUrl").isNull()).isTrue();
        assertThat(remainingItem.path("wanUrl").stringValue()).isEqualTo("https://example.test/two");
        assertThat(remaining.path("counts").path("total").asLong()).isOne();
        assertThat(remaining.path("counts").path("placed").asLong()).isZero();
    }

    @Test
    void rejectsUnsafeLinksUnexpectedFieldsAndBadRevisionsWithoutWriting() throws Exception {
        var owner = cardOwner("CardInputProbe");
        String path = "/api/me/cards";
        String valid = linkRequest(0, "有效名称", null, Map.of("wanUrl", "https://example.test/"));
        assertError(get(path), 401, "UNAUTHENTICATED");
        assertError(get("/api/me/plugins"), 401, "UNAUTHENTICATED");
        assertError(api("POST", path, owner.cookie(), null, valid), 403, "FORBIDDEN");
        assertError(api("GET", path + "?page=41", owner.cookie(), null, null), 400, "INVALID_REQUEST");
        assertError(api("GET", path + "?type=memo", owner.cookie(), null, null), 400, "UNSUPPORTED_CARD_TYPE");
        for (String url : new String[] { "", "//example.test", "file:///tmp/data", "javascript:void(0)", "http:///no-host",
                "https://@example.test/", "http://user:password@example.test/", "http://example.test:99999/", "http://example.test:/",
                "https://example.test/a b", "https://example.test/%zz", "https://example.test/" + "a".repeat(2048) }) {
            var bad = api("POST", path, owner.cookie(), owner.token(), linkRequest(0, "有效名称", null, Map.of("wanUrl", url)));
            assertError(bad, 400, "INVALID_CARD_URL");
            assertThat(bad.body()).doesNotContain("password@example.test");
        }
        assertError(api("POST", path, owner.cookie(), owner.token(), linkRequest(0, "有效名称", null, Map.of())), 400, "INVALID_CARD_URL");
        assertError(api("POST", path, owner.cookie(), owner.token(), linkRequest(0, "有效名称", null,
                Map.of("wanUrl", "https://example.test/", "icon", "remote"))), 400, "INVALID_CARD_CONFIG");
        assertError(api("POST", path, owner.cookie(), owner.token(), linkRequest(0, "有效名称", "custom-css",
                Map.of("wanUrl", "https://example.test/"))), 400, "INVALID_CARD_STYLE");
        assertError(api("POST", path, owner.cookie(), owner.token(), linkRequest(0, "😀".repeat(65), null,
                Map.of("wanUrl", "https://example.test/"))), 400, "INVALID_CARD_TITLE");
        for (String field : new String[] { "workspaceId", "userId", "configVersion" }) {
            var injected = json.readTree(valid).asObject().put(field, true);
            assertError(api("POST", path, owner.cookie(), owner.token(), json.writeValueAsString(injected)), 400, "INVALID_REQUEST");
        }
        for (String malformedRevision : new String[] { "0.0", "\"0\"", "null", "-1", "9223372036854775808" }) {
            String bad = valid.replace("\"baseRevision\":0", "\"baseRevision\":" + malformedRevision);
            assertError(api("POST", path, owner.cookie(), owner.token(), bad), 400, "INVALID_REQUEST");
        }
        assertError(api("POST", path, owner.cookie(), owner.token(), valid + " ".repeat(65_536)), 413, "REQUEST_TOO_LARGE");
        var initial = successData(api("GET", path, owner.cookie(), null, null));
        assertThat(initial.path("revision").asLong()).isZero();
        assertThat(initial.path("items").size()).isZero();

        String prefix = "https://example.test/";
        String longest = prefix + "a".repeat(2048 - prefix.length());
        assertThat(longest.length()).isEqualTo(2048);
        var card = createLink(owner, 0, "😀".repeat(64), null, Map.of("lanUrl", longest, "wanUrl", longest));
        assertThat(card.path("title").stringValue()).isEqualTo("😀".repeat(64));
        assertThat(card.path("config").path("wanUrl").stringValue()).isEqualTo(longest);
        // 最长地址在列表摘要中原样返回，JSON 提取不截断、不改写。
        var listed = successData(api("GET", path, owner.cookie(), null, null)).path("items").get(0);
        assertThat(listed.path("lanUrl").stringValue()).isEqualTo(longest);
        assertThat(listed.path("wanUrl").stringValue()).isEqualTo(longest);
        String cardPath = path + "/" + card.path("id").stringValue();
        assertError(api("PATCH", cardPath, owner.cookie(), owner.token(), "{\"baseRevision\":1,\"type\":\"memo\"}"), 400, "INVALID_REQUEST");
        assertError(api("PATCH", cardPath, owner.cookie(), owner.token(), "{\"baseRevision\":1,\"isPublic\":true}"), 403, "PUBLISHING_FORBIDDEN");
        assertError(api("DELETE", cardPath + "?baseRevision=1", owner.cookie(), null, null), 403, "FORBIDDEN");
    }

    @Test
    void competingCardWritesWithTheSameRevisionCannotBothCommit() throws Exception {
        var owner = cardOwner("CardRaceProbe");
        var start = new CountDownLatch(1);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = workers.submit(() -> { start.await(); return postLink(owner, 0, "First", Map.of("wanUrl", "https://one.test/")); });
            var second = workers.submit(() -> { start.await(); return postLink(owner, 0, "Second", Map.of("wanUrl", "https://two.test/")); });
            start.countDown();
            var left = first.get(10, TimeUnit.SECONDS);
            var right = second.get(10, TimeUnit.SECONDS);
            assertThat(new int[] { left.statusCode(), right.statusCode() }).containsExactlyInAnyOrder(201, 409);
            assertError(left.statusCode() == 409 ? left : right, 409, "REVISION_CONFLICT");
        }
        var result = successData(api("GET", "/api/me/cards", owner.cookie(), null, null));
        assertThat(result.path("revision").asLong()).isOne();
        assertThat(result.path("items").size()).isOne();
    }

    @Test
    void rollsBackNewCardIfWorkspaceRevisionCannotBeWritten() throws Exception {
        var owner = cardOwner("CardRollbackProbe");
        var jdbc = new JdbcTemplate(dataSource);
        // 注入只影响该工作区的修订号写入错误，验证插入发生后不会留下半次保存。
        jdbc.execute("""
                CREATE TRIGGER reject_card_fixture_revision BEFORE UPDATE ON workspaces FOR EACH ROW
                BEGIN
                    IF OLD.id = '%s' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'test revision failure'; END IF;
                END
                """.formatted(owner.account().workspaceId()));
        try {
            var failed = postLink(owner, 0, "Rollback", Map.of("wanUrl", "https://rollback.test/"));
            assertError(failed, 503, "DATABASE_UNAVAILABLE");
            assertThat(failed.body()).doesNotContain("test revision failure");
            var unchanged = successData(api("GET", "/api/me/cards", owner.cookie(), null, null));
            assertThat(unchanged.path("items").size()).isZero();
            assertThat(unchanged.path("revision").asLong()).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER reject_card_fixture_revision");
        }
    }

    @Test
    void enforcesCountAndUtf8DataQuotasIndependentlyAndCanFreeSpace() throws Exception {
        var many = cardOwner("CardCountProbe");
        var rows = new ArrayList<CardService.Card>();
        var smallConfig = json.createObjectNode().put("wanUrl", "https://example.test/");
        for (int i = 0; i < 999; i++) rows.add(fixtureCard("批量 " + i, smallConfig));
        seedCards(many, rows);
        createLink(many, 0, "第 1000 张", null, Map.of("wanUrl", "https://example.test/"));
        assertError(postLink(many, 1, "第 1001 张", Map.of("wanUrl", "https://example.test/")), 409, "CARD_COUNT_LIMIT");
        var middle = successData(api("GET", "/api/me/cards?type=link&page=20", many.cookie(), null, null));
        var last = successData(api("GET", "/api/me/cards?type=link&page=40", many.cookie(), null, null));
        assertThat(middle.path("items").size()).isEqualTo(25);
        assertThat(middle.path("hasMore").asBoolean()).isTrue();
        assertThat(last.path("items").size()).isEqualTo(25);
        assertThat(last.path("hasMore").asBoolean()).isFalse();
        assertThat(last.path("counts").path("total").asLong()).isEqualTo(1000);
        assertThat(middle.path("counts").path("total").asLong()).isEqualTo(1000);
        assertThat(last.path("revision").asLong()).isOne();

        var large = cardOwner("CardBytesProbe");
        var small = fixtureCard("小卡", smallConfig);
        String prefix = "https://example.test/";
        String url = prefix + "😀".repeat(2048 - prefix.length());
        var longConfig = json.createObjectNode().put("lanUrl", url).put("wanUrl", url);
        long limit = 2L * 1024 * 1024;
        long used = json.writeValueAsBytes(small).length;
        var big = fixtureCard("大卡", longConfig);
        int bigBytes = json.writeValueAsBytes(big).length;
        rows.clear();
        rows.add(small);
        rows.add(big);
        used += bigBytes;
        while (used + bigBytes <= limit) {
            rows.add(fixtureCard(big.title(), longConfig));
            used += bigBytes;
        }
        // 用末尾的一张较短实例把剩余容量压到不足扩展小卡，保留真实 JSON 和实际 UTF-8 计量。
        if (limit - used >= bigBytes - json.writeValueAsBytes(small).length) {
            rows.add(fixtureCard("补足", json.createObjectNode().put("wanUrl", prefix + "x".repeat(1024))));
        }
        seedCards(large, rows);
        var over = postLink(large, 0, "大卡", Map.of("lanUrl", url, "wanUrl", url));
        assertError(over, 409, "CARD_DATA_LIMIT");
        var grow = api("PATCH", "/api/me/cards/" + small.id(), large.cookie(), large.token(),
                json.writeValueAsString(Map.of("baseRevision", 0, "config", longConfig)));
        assertError(grow, 409, "CARD_DATA_LIMIT");
        var unchanged = successData(api("GET", "/api/me/cards/" + small.id(), large.cookie(), null, null));
        assertThat(unchanged.path("revision").asLong()).isZero();
        assertThat(unchanged.path("card").path("config")).isEqualTo(smallConfig);
        assertThat(api("DELETE", "/api/me/cards/" + big.id() + "?baseRevision=0", large.cookie(), large.token(), null).statusCode()).isEqualTo(204);
        createLink(large, 1, "大卡", null, Map.of("lanUrl", url, "wanUrl", url));
    }

    private CardOwner cardOwner(String username) throws Exception {
        String password = "a disposable test password";
        var account = createMember(username, "ACTIVE", password);
        var csrf = csrf(loggedInCookie(username, password));
        return new CardOwner(account, csrf.cookie(), csrf.token());
    }

    private JsonNode createLink(CardOwner owner, long revision, String title, String style, Map<String, String> config) throws Exception {
        var response = api("POST", "/api/me/cards", owner.cookie(), owner.token(), linkRequest(revision, title, style, config));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        var snapshot = successData(response);
        assertThat(snapshot.path("revision").asLong()).isEqualTo(revision + 1);
        return snapshot.path("card");
    }

    private HttpResponse<String> postLink(CardOwner owner, long revision, String title, Map<String, String> config) throws Exception {
        return api("POST", "/api/me/cards", owner.cookie(), owner.token(), linkRequest(revision, title, null, config));
    }

    private String linkRequest(long revision, String title, String style, Map<String, String> config) {
        var body = json.createObjectNode().put("baseRevision", revision).put("type", "link").put("title", title);
        if (style != null) body.put("style", style);
        var configNode = body.putObject("config");
        config.forEach(configNode::put);
        return json.writeValueAsString(body);
    }

    private CardService.Card fixtureCard(String title, JsonNode config) {
        return new CardService.Card(UUID.randomUUID().toString(), "link", 1, title, "light", false, config, null);
    }

    private void seedCards(CardOwner owner, List<CardService.Card> fixtures) {
        var values = fixtures.stream().map(card -> new Object[] { card.id(), owner.account().workspaceId(), card.title(),
                json.writeValueAsString(card.config()), json.writeValueAsBytes(card).length }).toList();
        new JdbcTemplate(dataSource).batchUpdate("""
                INSERT INTO card_instances (id, workspace_id, type, config_version, title, style, config, data_bytes)
                VALUES (?, ?, 'link', 1, ?, 'light', ?, ?)
                """, values);
    }

    private record CardOwner(AccountFixture account, String cookie, String token) {}

    @Test
    void savesAndReadsOnlyTheCurrentWorkspacesPlacedCards() throws Exception {
        var a = layoutOwner("LayoutOwnerA");
        var b = layoutOwner("LayoutOwnerB");
        String aId = cardId(createLink(a, 0, "本人相册", "dark", Map.of("lanUrl", "http://album.home.test/a")));
        String unplaced = cardId(createLink(a, 1, "未放置备份", null, Map.of("wanUrl", "https://backup.test/")));
        String bId = cardId(createLink(b, 0, "乙的服务", null, Map.of("wanUrl", "https://other.test/")));
        assertError(get("/api/me/layout"), 401, "UNAUTHENTICATED");
        assertError(api("PUT", "/api/me/layout", a.cookie(), null, "{\"baseRevision\":2,\"items\":[]}"), 403, "FORBIDDEN");
        var before = layout(a);
        assertThat(before.path("maxRows").asInt()).isEqualTo(2400);
        assertThat(before.path("layout").path("columns").asInt()).isEqualTo(24);
        assertThat(before.path("revision").asLong()).isEqualTo(2);
        assertThat(before.path("cards").size()).isEqualTo(2);
        assertThat(before.toString()).doesNotContain(bId, "other.test");
        assertThat(home(a).path("cards").size()).isZero();

        // 一次提交同时放置已有卡、创建临时卡并编辑资料；两个矩形恰好贴边。
        var saved = successData(putLayout(a, 2,
                List.of(position(aId, 1, 0, 5, 1), temporaryPosition("tmp-1", 6, 0, 6, 1)),
                List.of(newLink("tmp-1", "新建的入口")), List.of(Map.of("cardId", aId, "title", "画布相册", "style", "soft"))));
        assertThat(saved.path("revision").asLong()).isEqualTo(3);
        String created = saved.path("newCardIds").path("tmp-1").stringValue();
        assertThat(UUID.fromString(created).toString()).isEqualTo(created);
        var aHome = home(a);
        assertThat(aHome.path("layout").path("items").get(0)).isEqualTo(json.valueToTree(position(aId, 1, 0, 5, 1)));
        assertThat(aHome.path("cards").size()).isEqualTo(2);
        assertThat(aHome.toString()).contains(aId, created, "画布相册", "album.home.test", "新建的入口").doesNotContain(unplaced, bId, "backup.test");
        assertThat(layout(a).path("layout")).isEqualTo(aHome.path("layout"));
        assertThat(home(b).path("cards").size()).isZero();
        assertThat(successData(putLayout(b, 1, List.of(position(bId, 0, 0, 12, 1)), List.of(), List.of()))
                .path("revision").asLong()).isEqualTo(2);
        assertThat(home(b).toString()).contains(bId).doesNotContain(aId, created, "album.home.test");
        for (String cookie : new String[] { null, a.cookie(), b.cookie() }) {
            var guest = successData(api("GET", "/api/home?view=public", cookie, null, null));
            assertThat(guest.has("viewer")).isFalse();
            assertThat(guest.path("cards").size()).isZero();
            assertThat(guest.path("layout").path("items").size()).isZero();
        }
        assertThat(placed(a, aId)).isTrue();
        assertThat(placed(a, unplaced)).isFalse();
        var aCounts = successData(api("GET", "/api/me/cards", a.cookie(), null, null)).path("counts");
        assertThat(aCounts.path("total").asLong()).isEqualTo(3);
        assertThat(aCounts.path("placed").asLong()).isEqualTo(2);

        // 数据管理的内容更新不改变坐标。画布移出只改摆放，重新放置仍可使用原卡片 ID。
        successData(api("PATCH", "/api/me/cards/" + aId, a.cookie(), a.token(), "{\"baseRevision\":3,\"title\":\"资料编辑\"}"));
        var afterEdit = home(a);
        assertThat(afterEdit.path("layout")).isEqualTo(aHome.path("layout"));
        assertThat(afterEdit.toString()).contains("资料编辑").doesNotContain("画布相册");
        assertThat(successData(putLayout(a, 4, List.of(position(created, 6, 0, 6, 1)), List.of(), List.of()))
                .path("revision").asLong()).isEqualTo(5);
        assertThat(home(a).toString()).doesNotContain(aId);
        assertThat(placed(a, aId)).isFalse();
        assertThat(successData(api("GET", "/api/me/cards", a.cookie(), null, null)).path("counts").path("placed").asLong()).isOne();
        assertThat(successData(api("GET", "/api/me/cards/" + aId, a.cookie(), null, null)).path("card").path("title").stringValue())
                .isEqualTo("资料编辑");
        successData(putLayout(a, 5, List.of(position(aId, 20, 2399, 4, 1)), List.of(), List.of()));
        assertThat(placed(a, aId)).isTrue();
        assertThat(api("DELETE", "/api/me/cards/" + aId + "?baseRevision=6", a.cookie(), a.token(), null).statusCode()).isEqualTo(204);
        assertThat(layout(a).path("layout").path("items").size()).isZero();
        assertThat(new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM layout_items WHERE card_id = ?", Long.class, aId)).isZero();
        assertError(putLayout(a, 6, List.of(position(aId, 0, 0, 5, 1)), List.of(), List.of()), 409, "REVISION_CONFLICT");
    }

    @Test
    void rejectsInvalidReferencesAndGeometryWithoutChangingTheSnapshot() throws Exception {
        var owner = layoutOwner("LayoutValidationA");
        var other = layoutOwner("LayoutValidationB");
        var cfg = Map.of("wanUrl", "https://valid.test/");
        String a = cardId(createLink(owner, 0, "第一张", null, cfg));
        String b = cardId(createLink(owner, 1, "第二张", null, cfg));
        String otherId = cardId(createLink(other, 0, "他人卡片", null, cfg));
        var before = layout(owner);
        assertError(putLayout(owner, 2, List.of(position(otherId, 0, 0, 6, 1)), List.of(), List.of()), 404, "CARD_NOT_FOUND");
        assertError(putLayout(owner, 2, List.of(), List.of(), List.of(Map.of("cardId", otherId, "title", "不是我的卡片"))), 404, "CARD_NOT_FOUND");
        assertError(putLayout(owner, 2, List.of(position(a, 0, 0, 6, 2), position(b, 5, 1, 6, 1)), List.of(), List.of()), 422, "GRID_OVERLAP");
        assertError(putLayout(owner, 2, List.of(position(a, 0, 0, 6, 1), position(a, 6, 0, 6, 1)), List.of(), List.of()), 422, "GRID_DUPLICATE_CARD");
        assertError(putLayout(owner, 2, List.of(position(a, 20, 0, 6, 1)), List.of(), List.of()), 422, "GRID_BOUNDS");
        assertError(putLayout(owner, 2, List.of(position(a, 0, 2399, 6, 2)), List.of(), List.of()), 422, "GRID_BOUNDS");
        assertError(putLayout(owner, 2, List.of(position(a, 0, 0, 3, 1)), List.of(), List.of()), 422, "GRID_MIN_SIZE");
        assertError(putLayout(owner, 2, List.of(), List.of(newLink("void", "幽灵卡片")), List.of()), 422, "LAYOUT_REFERENCE");
        assertError(putLayout(owner, 2, List.of(temporaryPosition("missing", 0, 0, 6, 1)), List.of(), List.of()), 422, "LAYOUT_REFERENCE");
        assertError(putLayout(owner, 2, List.of(), List.of(), List.of(Map.of("cardId", a, "isPublic", true))), 403, "PUBLISHING_FORBIDDEN");
        for (String decimal : List.of("1.0", "\"1\"", "2147483648")) {
            String body = "{\"baseRevision\":2,\"items\":[{\"cardId\":\"%s\",\"x\":%s,\"y\":0,\"w\":6,\"h\":1}]}".formatted(a, decimal);
            assertError(api("PUT", "/api/me/layout", owner.cookie(), owner.token(), body), 400, "INVALID_REQUEST");
        }
        assertError(putLayout(owner, 2, java.util.Collections.nCopies(1001, position(a, 0, 0, 6, 1)), List.of(), List.of()), 422, "LAYOUT_LIMIT");
        assertThat(layout(owner)).isEqualTo(before);
    }

    @Test
    void rollsBackNewCardsEditsAndReplacedPositionsIfLayoutInsertFails() throws Exception {
        var owner = layoutOwner("LayoutRollbackProbe");
        String id = cardId(createLink(owner, 0, "不会被覆盖", null, Map.of("wanUrl", "https://keep.test/")));
        successData(putLayout(owner, 1, List.of(position(id, 0, 2, 6, 1)), List.of(), List.of()));
        var before = layout(owner);
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("""
                CREATE TRIGGER reject_fixture_layout BEFORE INSERT ON layout_items FOR EACH ROW
                BEGIN
                    IF NEW.workspace_id = '%s' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'fixture layout failure'; END IF;
                END
                """.formatted(owner.account().workspaceId()));
        try {
            var failed = putLayout(owner, 2, List.of(position(id, 0, 1, 6, 1), temporaryPosition("tmp", 6, 1, 6, 1)),
                    List.of(newLink("tmp", "不会入库")), List.of(Map.of("cardId", id, "title", "不会保存")));
            assertError(failed, 503, "DATABASE_UNAVAILABLE");
            assertThat(failed.body()).doesNotContain("fixture layout failure");
            assertThat(layout(owner)).isEqualTo(before);
            assertThat(home(owner).path("layout")).isEqualTo(before.path("layout"));
        } finally {
            jdbc.execute("DROP TRIGGER reject_fixture_layout");
        }
    }

    @Test
    void cardCreationAndLayoutSaveShareOneRevisionUnderConcurrency() throws Exception {
        var owner = layoutOwner("LayoutRaceProbe");
        var start = new CountDownLatch(1);
        HttpResponse<String> a;
        HttpResponse<String> b;
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var layout = workers.submit(() -> {
                start.await();
                return putLayout(owner, 0, List.of(temporaryPosition("tmp", 0, 0, 6, 1)), List.of(newLink("tmp", "布局事务")), List.of());
            });
            var card = workers.submit(() -> {
                start.await();
                return postLink(owner, 0, "资料事务", Map.of("wanUrl", "https://race.test/"));
            });
            start.countDown();
            a = layout.get(10, TimeUnit.SECONDS);
            b = card.get(10, TimeUnit.SECONDS);
        }
        if (a.statusCode() == 200) assertError(b, 409, "REVISION_CONFLICT");
        else { assertError(a, 409, "REVISION_CONFLICT"); assertThat(b.statusCode()).isEqualTo(201); }
        var saved = layout(owner);
        assertThat(saved.path("revision").asLong()).isOne();
        assertThat(saved.path("cards").size()).isOne();
        assertThat(home(owner).path("cards").size()).isEqualTo(a.statusCode() == 200 ? 1 : 0);
    }

    @Test
    void layoutCreationSharesTheDataPagesWorkspaceQuota() throws Exception {
        var owner = layoutOwner("LayoutQuotaProbe");
        var rows = new ArrayList<CardService.Card>();
        var config = json.createObjectNode().put("wanUrl", "https://example.test/");
        for (int i = 0; i < 999; i++) rows.add(fixtureCard("个人资料 " + i, config));
        seedCards(owner, rows);
        assertError(putLayout(owner, 0, List.of(temporaryPosition("tmp-1", 0, 0, 6, 1), temporaryPosition("tmp-2", 6, 0, 6, 1)),
                List.of(newLink("tmp-1", "新卡 1"), newLink("tmp-2", "新卡 2")), List.of()), 409, "CARD_COUNT_LIMIT");
        assertThat(layout(owner).path("revision").asLong()).isZero();
        assertThat(layout(owner).path("cards").size()).isEqualTo(999);
        assertThat(home(owner).path("cards").size()).isZero();
    }

    @Test
    void qWeatherSettingsAreAdminOnlyAndNeverReturnTheKey() throws Exception {
        var member = layoutOwner("QWeatherMemberProbe");
        var admin = layoutOwner("QWeatherAdminProbe");
        var jdbc = new JdbcTemplate(dataSource);
        String previous = jdbc.queryForObject("SELECT qweather_settings FROM site_settings WHERE id=1", String.class);
        jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?", admin.account().id());
        try {
            assertError(get("/api/admin/weather"), 401, "UNAUTHENTICATED");
            assertError(api("GET", "/api/admin/weather", member.cookie(), null, null), 403, "FORBIDDEN");
            var draft = Map.of("enabled", true, "host", "example.qweatherapi.com", "key", "fixture-secret", "perMinute", 25);
            var saved = api("PATCH", "/api/admin/weather", admin.cookie(), admin.token(), json.writeValueAsString(draft));
            assertThat(saved.body()).doesNotContain("fixture-secret");
            assertThat(successData(saved).path("keySet").asBoolean()).isTrue();
            var keep = Map.of("enabled", true, "host", "example.qweatherapi.com", "key", "", "perMinute", 20);
            assertThat(successData(api("PATCH", "/api/admin/weather", admin.cookie(), admin.token(), json.writeValueAsString(keep)))
                    .path("keySet").asBoolean()).isTrue();
            var bad = Map.of("enabled", true, "host", "127.0.0.1", "key", "fixture-secret", "perMinute", 25);
            assertError(api("PATCH", "/api/admin/weather", admin.cookie(), admin.token(), json.writeValueAsString(bad)),
                    400, "QWEATHER_CONFIG_INVALID");
        } finally {
            jdbc.update("UPDATE site_settings SET qweather_settings=? WHERE id=1", previous);
        }
    }

    @Test
    void weatherReadsOnlyOwnedOrPublishedCardsAndKeepsCoordinatesPrivate() throws Exception {
        var owner = layoutOwner("WeatherOwnerProbe");
        var publisher = layoutOwner("WeatherPublisherProbe");
        var jdbc = new JdbcTemplate(dataSource);
        String previousSource = publishingWorkspace(jdbc);
        var config = Map.of("city", "上海", "unit", "C", "latitude", 31.2, "longitude", 121.5);
        try {
            assignPublishingFixture(jdbc, publisher);
            var request = Map.of("baseRevision", 0, "type", "weather", "title", "个人天气", "style", "current", "config", config);
            var personal = successData(api("POST", "/api/me/cards", owner.cookie(), owner.token(), json.writeValueAsString(request)));
            String privateId = personal.path("card").path("id").stringValue();
            assertThat(privateId).isNotBlank();
            assertError(get("/api/me/weather?ids=" + privateId), 401, "UNAUTHENTICATED");
            assertError(get("/api/me/weather/preview?city=Shanghai"), 401, "UNAUTHENTICATED");
            assertThat(successData(api("GET", "/api/me/weather/preview?city=Shanghai&style=current", owner.cookie(), null, null)).isNull()).isTrue();
            assertError(api("GET", "/api/me/weather/preview?city=Shanghai&style=invalid", owner.cookie(), null, null),
                    400, "INVALID_CARD_CONFIG");
            assertThat(successData(api("GET", "/api/me/weather?ids=" + privateId, publisher.cookie(), null, null)).size()).isZero();
            assertThat(successData(api("GET", "/api/public/weather?ids=" + privateId, null, null, null)).size()).isZero();
            var privateWeather = successData(api("GET", "/api/me/weather?ids=" + privateId, owner.cookie(), null, null)).path(privateId);
            assertThat(privateWeather.isNull() || privateWeather.isMissingNode()).as("未启用服务时无天气").isTrue();
            var saved = successData(putGuest(publisher, 0, List.of(temporaryPosition("weather", 0, 0, 6, 4)),
                    List.of(Map.of("clientId", "weather", "type", "weather", "title", "访客天气", "style", "alert", "config", config)), List.of()));
            String publicId = saved.path("newCardIds").path("weather").stringValue();
            var published = guest(null).path("cards").get(0);
            assertThat(published.path("config").toString()).contains("上海", "C").doesNotContain("latitude", "longitude");
            var publicWeather = successData(api("GET", "/api/public/weather?ids=" + publicId, null, null, null)).path(publicId);
            assertThat(publicWeather.isNull() || publicWeather.isMissingNode()).as("未启用服务时无天气").isTrue();
            successData(putGuest(publisher, 1, List.of(), List.of(), List.of()));
            assertThat(successData(api("GET", "/api/public/weather?ids=" + publicId, null, null, null)).size()).isZero();
        } finally {
            jdbc.update("UPDATE site_settings SET publishing_workspace_id = ? WHERE id = 1", previousSource);
        }
    }

    @Test
    void guestPageIsSharedByAdminsAndIsolatedFromPersonalWorkspaces() throws Exception {
        var publisher = layoutOwner("PublicationSourceProbe");
        var other = layoutOwner("PublicationReaderProbe");
        var jdbc = new JdbcTemplate(dataSource);
        String previousSource = publishingWorkspace(jdbc);
        String endpoint = "/api/admin/guest-layout";
        try {
            assignPublishingFixture(jdbc, publisher);
            assertError(get(endpoint), 401, "UNAUTHENTICATED");
            assertError(api("GET", endpoint, other.cookie(), null, null), 403, "FORBIDDEN");
            assertError(putGuest(other, 0, List.of(), List.of(), List.of()), 403, "FORBIDDEN");
            assertError(api("PUT", endpoint, publisher.cookie(), null, "{}"), 403, "FORBIDDEN");
            assertThat(home(publisher).path("canPublish").asBoolean()).isTrue();
            String personal = cardId(createLink(publisher, 0, "仅本人资料", null, Map.of("wanUrl", "https://private-note.test/")));
            successData(putLayout(publisher, 1, List.of(position(personal, 0, 0, 6, 1)), List.of(), List.of()));
            var before = layout(publisher);
            assertThat(guestEditor(publisher).path("cards").size()).isZero();
            assertError(putGuest(publisher, 0, List.of(position(personal, 0, 0, 6, 1)), List.of(), List.of()), 404, "CARD_NOT_FOUND");
            var items = List.of(temporaryPosition("new", 18, 9, 6, 1));
            assertError(putGuest(publisher, 0, items, List.of(Map.of("clientId", "new", "type", "link", "title", "内网",
                    "config", Map.of("lanUrl", "http://local.test/"))), List.of()), 400, "INVALID_CARD_URL");
            assertThat(guest(null).path("cards").size()).isZero();
            var link = new java.util.HashMap<>(newLink("new", "访客专用"));
            link.put("appearance", Map.of("css", "hidden"));
            assertError(putGuest(publisher, 0, items, List.of(link), List.of()), 400, "INVALID_CARD_APPEARANCE");
            link.put("appearance", Map.of("background", "#DDEEFF", "border", Map.of("width", 0)));
            var saved = successData(putGuest(publisher, 0, items, List.of(link), List.of()));
            String id = saved.path("newCardIds").path("new").stringValue();
            jdbc.update("UPDATE card_instances SET config=JSON_SET(config,'$.lanUrl','http://private.test/','$.secret','hidden') WHERE id=?", id);
            var page = guest(null);
            assertThat(page).isEqualTo(guest(publisher.cookie())).isEqualTo(guest(other.cookie())).isEqualTo(successData(get("/api/home")));
            assertThat(page.path("layout").path("items")).isEqualTo(json.valueToTree(List.of(position(id, 18, 9, 6, 1))));
            var style = page.path("cards").get(0).path("appearance");
            assertThat(style.path("background").stringValue()).isEqualTo("#ddeeff");
            assertThat(style.path("border").path("width").asInt()).isZero();
            assertThat(guestEditor(publisher).path("cards").get(0).path("appearance")).isEqualTo(style);
            assertThat(page.toString()).contains("访客专用", "https://new.test/").doesNotContain(personal, "private-note", "viewer",
                    "canPublish", "clientNetwork", "lanUrl", "isPublic", "hidden", "private.test", "configVersion");
            assertThat(layout(publisher)).isEqualTo(before);
            assertError(putLayout(publisher, 2, List.of(position(id, 0, 0, 6, 1)), List.of(), List.of()), 404, "CARD_NOT_FOUND");
            assertError(api("GET", "/api/me/cards/" + id, publisher.cookie(), null, null), 404, "CARD_NOT_FOUND");
            jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?", other.account().id());
            assertThat(guestEditor(other).path("revision").asLong()).isOne();
            assertError(putGuest(other, 0, List.of(), List.of(), List.of()), 409, "REVISION_CONFLICT");
            assertThat(guest(null)).isEqualTo(page);
            successData(putGuest(other, 1, List.of(position(id, 2, 1, 8, 1)), List.of(),
                    List.of(Map.of("cardId", id, "title", "共同维护", "config", Map.of("wanUrl", "https://changed.test/")))));
            assertThat(guest(null).toString()).contains("共同维护", "changed.test");
            assertThat(guest(null).path("cards").get(0).path("appearance")).isEqualTo(style);
            jdbc.update("UPDATE card_instances SET appearance=JSON_SET(appearance,'$.secret','hidden') WHERE id=?", id);
            assertThat(guest(null).path("cards").get(0).has("appearance")).isFalse();
            successData(putGuest(other, 2, List.of(position(id, 2, 1, 8, 1)), List.of(),
                    List.of(Map.of("cardId", id, "appearance", Map.of()))));
            assertThat(guestEditor(other).path("cards").get(0).path("appearance").isEmpty()).isTrue();
            assertThat(guest(null).path("cards").get(0).has("appearance")).isFalse();
            successData(putGuest(other, 3, List.of(), List.of(), List.of()));
            assertThat(guest(null).path("cards").size()).isZero();
            assertThat(guestEditor(publisher).path("cards").size()).isZero();
            assertThat(layout(publisher)).isEqualTo(before);
            assertThat(api("GET", "/api/admin/audit?size=100", other.cookie(), null, null).body())
                    .contains("GUEST_LAYOUT_PUBLISH", "REVISION_CONFLICT").doesNotContain("共同维护", "changed.test");
        } finally {
            jdbc.update("UPDATE site_settings SET publishing_workspace_id = ? WHERE id = 1", previousSource);
            jdbc.update("UPDATE users SET role='MEMBER' WHERE id IN (?,?)", publisher.account().id(), other.account().id());
        }
    }

    private JsonNode guestEditor(CardOwner actor) throws Exception {
        return successData(api("GET", "/api/admin/guest-layout", actor.cookie(), null, null));
    }

    private HttpResponse<String> putGuest(CardOwner actor, long revision, List<?> items, List<?> newCards, List<?> updates) throws Exception {
        return api("PUT", "/api/admin/guest-layout", actor.cookie(), actor.token(), json.writeValueAsString(
                Map.of("baseRevision", revision, "items", items, "newCards", newCards, "cardUpdates", updates)));
    }

    @Test
    void rejectsLegacyPublicationFlagsEvenForAdmins() throws Exception {
        var member = layoutOwner("PublicationDeniedMember");
        var admin = layoutOwner("PublicationDeniedAdmin");
        var publisher = layoutOwner("PublicationCrossOwner");
        var jdbc = new JdbcTemplate(dataSource);
        String previousSource = publishingWorkspace(jdbc);
        try {
            jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", admin.account().id());
            assignPublishingFixture(jdbc, publisher);
            for (var outsider : List.of(member, admin)) {
                String id = cardId(createLink(outsider, 0, "不可公开", null, Map.of("wanUrl", "https://example.test/")));
                assertThat(home(outsider).path("canPublish").asBoolean()).isEqualTo(outsider == admin);
                assertThat(layout(outsider).path("canPublish").asBoolean()).isFalse();
                var before = layout(outsider);
                String attempted = linkRequest(1, "公开尝试", null, Map.of("wanUrl", "https://example.test/"));
                for (boolean flag : new boolean[] { true, false }) {
                    // 新建不再接受公开字段：任何账号（含发布管理员）带 isPublic 的创建请求都按未知字段拒绝。
                    assertError(api("POST", "/api/me/cards", outsider.cookie(), outsider.token(),
                            json.readTree(attempted).asObject().put("isPublic", flag).toString()), 400, "INVALID_REQUEST");
                    assertError(api("PATCH", "/api/me/cards/" + id, outsider.cookie(), outsider.token(),
                            json.writeValueAsString(Map.of("baseRevision", 1, "isPublic", flag))), 403, "PUBLISHING_FORBIDDEN");
                    assertError(putLayout(outsider, 1, List.of(position(id, 0, 0, 6, 1)), List.of(),
                            List.of(Map.of("cardId", id, "isPublic", flag))), 403, "PUBLISHING_FORBIDDEN");
                }
                assertError(putLayout(outsider, 1, List.of(temporaryPosition("new", 0, 0, 6, 1)),
                        List.of(Map.of("clientId", "new", "type", "link", "title", "公开尝试", "config", Map.of("wanUrl", "https://example.test/"), "isPublic", true)),
                        List.of()), 400, "INVALID_REQUEST");
                for (String malformed : List.of("null", "1", "\"true\"")) {
                    assertError(api("PATCH", "/api/me/cards/" + id, outsider.cookie(), outsider.token(),
                            "{\"baseRevision\":1,\"isPublic\":" + malformed + "}"), 400, "INVALID_REQUEST");
                }
                assertThat(layout(outsider)).isEqualTo(before);
                assertError(api("PATCH", "/api/me/cards/" + id, publisher.cookie(), publisher.token(),
                        "{\"baseRevision\":0,\"isPublic\":true}"), 403, "PUBLISHING_FORBIDDEN");
                // 即便站点指针误指已摆放且带旧标记的个人工作区，也不得对外提供数据。
                jdbc.update("UPDATE card_instances SET is_public = TRUE WHERE id = ?", id);
                successData(putLayout(outsider, 1, List.of(position(id, 0, 0, 6, 1)), List.of(), List.of()));
                assertThat(guest(null).path("cards").size()).isZero();
                jdbc.update("UPDATE site_settings SET publishing_workspace_id = ? WHERE id = 1", outsider.account().workspaceId());
                assertThat(guest(null).path("cards").size()).isZero();
                assertError(putGuest(publisher, 2, List.of(), List.of(), List.of()), 503, "GUEST_UNAVAILABLE");
                jdbc.update("UPDATE card_instances SET is_public = FALSE WHERE id = ?", id);
            }
        } finally {
            jdbc.update("UPDATE site_settings SET publishing_workspace_id = ? WHERE id = 1", previousSource);
            jdbc.update("UPDATE users SET role = 'MEMBER' WHERE id IN (?, ?)", admin.account().id(), publisher.account().id());
        }
    }

    @Test
    void doesNotPublishPartialChangesWhenTheWorkspaceTransactionRollsBack() throws Exception {
        var publisher = layoutOwner("PublicationRollbackProbe");
        var jdbc = new JdbcTemplate(dataSource);
        String previousSource = publishingWorkspace(jdbc);
        try {
            assignPublishingFixture(jdbc, publisher);
            var before = guestEditor(publisher);
            var items = List.of(temporaryPosition("new", 0, 0, 6, 1));
            var creations = List.of(newLink("new", "访客回滚"));
            jdbc.execute("""
                    CREATE TRIGGER reject_fixture_publication BEFORE UPDATE ON workspaces FOR EACH ROW
                    BEGIN
                        IF OLD.id = '%s' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'fixture publication failure'; END IF;
                    END
                    """.formatted(publishingWorkspace(jdbc)));
            try {
                assertError(putGuest(publisher, 0, items, creations, List.of()), 503, "DATABASE_UNAVAILABLE");
                assertThat(guestEditor(publisher)).isEqualTo(before);
                assertThat(guest(null).path("cards").size()).isZero();
            } finally {
                jdbc.execute("DROP TRIGGER reject_fixture_publication");
            }
            successData(putGuest(publisher, 0, items, creations, List.of()));
            assertThat(guest(null).path("cards").size()).isOne();
        } finally {
            jdbc.update("UPDATE site_settings SET publishing_workspace_id = ? WHERE id = 1", previousSource);
            jdbc.update("UPDATE users SET role = 'MEMBER' WHERE id = ?", publisher.account().id());
        }
    }

    private JsonNode guest(String cookie) throws Exception {
        var response = api("GET", "/api/home?view=public", cookie, null, null);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        return successData(response);
    }

    private static String publishingWorkspace(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT publishing_workspace_id FROM site_settings WHERE id = 1", String.class);
    }

    private static void assignPublishingFixture(JdbcTemplate jdbc, CardOwner publisher) {
        // 每个用例使用一个无个人归属、修订号从零开始的访客工作区。
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO workspaces (id, owner_user_id) VALUES (?,NULL)", id);
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", publisher.account().id());
        jdbc.update("UPDATE site_settings SET publishing_workspace_id = ? WHERE id = 1", id);
    }

    @Test
    void stagesOnlyOwnAvatarsAndBindsReplacesAndRemovesThemWithSavedProfile() throws Exception {
        var owner = layoutOwner("AvatarOwnerProbe");
        var other = layoutOwner("AvatarOtherProbe");
        var admin = layoutOwner("AvatarAdminProbe");
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", admin.account().id());
        try {
            byte[] png = ImageFixture.raster("png", 320, 240);
            assertError(postImage(owner.cookie(), null, "avatar", "image/png", HttpRequest.BodyPublishers.ofByteArray(png)), 403, "FORBIDDEN");
            var staged = stageImage(owner, "avatar", "image/png", png);
            String id = staged.path("id").stringValue(), url = staged.path("url").stringValue();
            assertThat(staged.path("width").asInt()).isEqualTo(160);
            assertThat(staged.path("height").asInt()).isEqualTo(120);
            assertThat(image(url, owner.cookie())).isNotEmpty();
            assertThat(successData(api("GET", "/api/me/profile", owner.cookie(), null, null)).path("avatarUrl").isNull()).isTrue();
            assertThat(home(owner).path("viewer").has("avatarUrl")).isFalse();
            assertError(get(url), 401, "UNAUTHENTICATED");
            assertError(get("/api/public/assets/" + id), 404, "MEDIA_NOT_FOUND");
            assertError(api("GET", url, other.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
            assertError(api("GET", url, admin.cookie(), null, null), 404, "MEDIA_NOT_FOUND");

            assertThat(saveAvatar(owner, id, "owner@example.test").path("avatarUrl").stringValue()).isEqualTo(url);
            assertThat(home(owner).path("viewer").path("avatarUrl").stringValue()).isEqualTo(url);
            assertThat(successData(api("GET", "/api/me/session", owner.cookie(), null, null)).path("avatarUrl").stringValue()).isEqualTo(url);
            assertThat(successData(api("GET", "/api/auth/csrf", owner.cookie(), null, null)).path("viewer").size()).isOne();
            assertThat(layout(owner).path("viewer").path("avatarUrl").stringValue()).isEqualTo(url);
            assertThat(home(other).toString()).doesNotContain(id);
            assertThat(guest(owner.cookie()).toString()).doesNotContain(id, "avatarUrl");
            assertThat(successData(api("GET", "/api/admin/users?q=AvatarOwnerProbe", admin.cookie(), null, null)).toString())
                    .doesNotContain(id, "avatarUrl", "owner@example.test");
            assertError(api("GET", url, admin.cookie(), null, null), 404, "MEDIA_NOT_FOUND");

            var foreign = stageImage(other, "avatar", "image/png", png);
            var wrongPurpose = stageImage(owner, "card_icon", "image/png", png);
            for (var candidate : List.of(foreign, wrongPurpose)) {
                assertError(api("PATCH", "/api/me/profile", owner.cookie(), owner.token(), json.writeValueAsString(Map.of(
                        "email", "not-saved@example.test", "avatarAssetId", candidate.path("id").stringValue()))), 404, "MEDIA_NOT_FOUND");
            }
            var unchanged = successData(api("GET", "/api/me/profile", owner.cookie(), null, null));
            assertThat(unchanged.path("avatarUrl").stringValue()).isEqualTo(url);
            assertThat(unchanged.path("email").stringValue()).isEqualTo("owner@example.test");

            var replacement = stageImage(owner, "avatar", "image/webp", ImageFixture.webp());
            String replacementId = replacement.path("id").stringValue(), replacementUrl = replacement.path("url").stringValue();
            assertThat(ImageIO.read(new ByteArrayInputStream(image(replacementUrl, owner.cookie()))).getWidth()).isEqualTo(32);
            assertThat(saveAvatar(owner, replacementId, null).path("avatarUrl").stringValue()).isEqualTo(replacementUrl);
            assertError(api("GET", url, owner.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
            assertThat(mediaFile(id)).exists();
            mediaCleanup.sweep();
            assertThat(mediaFile(id)).doesNotExist();
            assertThat(mediaFile(replacementId)).exists();
            assertThat(saveAvatar(owner, null, null).path("avatarUrl").isNull()).isTrue();
            assertThat(home(owner).path("viewer").has("avatarUrl")).isFalse();
            assertError(api("GET", replacementUrl, owner.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
            mediaCleanup.sweep();
            assertThat(mediaFile(replacementId)).doesNotExist();
        } finally {
            jdbc.update("UPDATE users SET role = 'MEMBER' WHERE id = ?", admin.account().id());
        }
    }

    @Test
    void rejectsInvalidOversizedAndOverQuotaUploadsWithoutAffectingAnotherAccount() throws Exception {
        var owner = layoutOwner("AvatarQuotaProbe");
        var other = layoutOwner("AvatarQuotaOther");
        byte[] png = ImageFixture.raster("png", 24, 24);
        assertError(postImage(owner.cookie(), owner.token(), "unrecognized", "image/png", HttpRequest.BodyPublishers.ofByteArray(png)), 400, "INVALID_MEDIA_PURPOSE");
        assertError(postImage(owner.cookie(), owner.token(), "avatar", "image/jpeg", HttpRequest.BodyPublishers.ofByteArray(png)), 415, "IMAGE_TYPE_MISMATCH");
        assertError(postImage(owner.cookie(), owner.token(), "avatar", "image/png",
                HttpRequest.BodyPublishers.ofString("not an image")), 415, "INVALID_IMAGE_FORMAT");
        byte[] large = new byte[512 * 1024 + 1];
        assertError(postImage(owner.cookie(), owner.token(), "avatar", "application/octet-stream",
                HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(large))), 413, "IMAGE_TOO_LARGE");
        byte[] jpeg = ImageFixture.raster("jpeg", 24, 48);
        var first = stageImage(owner, "avatar", "image/jpeg", jpeg);
        String id = first.path("id").stringValue(), url = first.path("url").stringValue();
        assertThat(ImageIO.read(new ByteArrayInputStream(image(url, owner.cookie()))).getHeight()).isEqualTo(48);
        for (int i = 1; i < 4; i++) stageImage(owner, "avatar", "image/png", png);
        assertError(postImage(owner.cookie(), owner.token(), "avatar", "image/png", HttpRequest.BodyPublishers.ofByteArray(png)), 409, "MEDIA_ACCOUNT_LIMIT");
        assertThat(stageImage(other, "avatar", "image/png", png).path("id").isString()).isTrue();
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets WHERE workspace_id = ?", Long.class,
                owner.account().workspaceId())).isEqualTo(4L);
        jdbc.update("UPDATE media_assets SET expires_at = DATE_SUB(CURRENT_TIMESTAMP(6), INTERVAL 1 SECOND) WHERE id = ?", id);
        assertError(api("GET", url, owner.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
        assertError(api("PATCH", "/api/me/profile", owner.cookie(), owner.token(), json.writeValueAsString(Map.of("avatarAssetId", id))),
                404, "MEDIA_NOT_FOUND");
        mediaCleanup.sweep();
        assertThat(mediaFile(id)).doesNotExist();
        assertThat(stageImage(owner, "avatar", "image/png", png).path("id").isString()).isTrue();
        // 处理中反复替换形成的小文件也计入账户总件数；即使字节不多也不能占满全站配额。
        jdbc.update("UPDATE media_assets SET state = 'RETIRED' WHERE workspace_id = ?", owner.account().workspaceId());
        for (int i = 0; i < 12; i++) jdbc.update("""
                INSERT INTO media_assets (id, workspace_id, purpose, state, size_bytes, width, height, expires_at)
                VALUES (?, ?, 'avatar', 'RETIRED', 10, 1, 1, DATE_ADD(CURRENT_TIMESTAMP(6), INTERVAL 1 MINUTE))
                """, UUID.randomUUID().toString(), owner.account().workspaceId());
        assertError(postImage(owner.cookie(), owner.token(), "avatar", "image/png", HttpRequest.BodyPublishers.ofByteArray(png)), 409, "MEDIA_ACCOUNT_LIMIT");
        assertThat(stageImage(other, "avatar", "image/png", png).path("id").isString()).isTrue();
    }

    @Test
    void rollsBackFileRegistrationAndProfileBindingFailures() throws Exception {
        var owner = layoutOwner("AvatarRollbackProbe");
        var jdbc = new JdbcTemplate(dataSource);
        byte[] png = ImageFixture.raster("png", 24, 24);
        var initial = stageImage(owner, "avatar", "image/png", png);
        String initialId = initial.path("id").stringValue(), initialUrl = initial.path("url").stringValue();
        saveAvatar(owner, initialId, "before@example.test");
        long files = managedFiles();
        jdbc.execute("""
                CREATE TRIGGER reject_fixture_media BEFORE INSERT ON media_assets FOR EACH ROW
                BEGIN
                    IF NEW.workspace_id = '%s' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'fixture media insert failure'; END IF;
                END
                """.formatted(owner.account().workspaceId()));
        try {
            assertError(postImage(owner.cookie(), owner.token(), "avatar", "image/png", HttpRequest.BodyPublishers.ofByteArray(png)), 503, "DATABASE_UNAVAILABLE");
            assertThat(managedFiles()).isEqualTo(files);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets WHERE workspace_id = ?", Long.class, owner.account().workspaceId())).isOne();
        } finally { jdbc.execute("DROP TRIGGER reject_fixture_media"); }
        var staged = stageImage(owner, "avatar", "image/png", png);
        String id = staged.path("id").stringValue(), url = staged.path("url").stringValue();
        jdbc.execute("""
                CREATE TRIGGER reject_fixture_avatar BEFORE UPDATE ON user_profiles FOR EACH ROW
                BEGIN
                    IF OLD.user_id = '%s' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'fixture avatar binding failure'; END IF;
                END
                """.formatted(owner.account().id()));
        try {
            assertError(api("PATCH", "/api/me/profile", owner.cookie(), owner.token(), json.writeValueAsString(Map.of(
                    "email", "not-saved@example.test", "avatarAssetId", id))), 503, "DATABASE_UNAVAILABLE");
            assertThat(home(owner).path("viewer").path("avatarUrl").stringValue()).isEqualTo(initialUrl);
            assertThat(image(initialUrl, owner.cookie())).isNotEmpty();
            assertThat(image(url, owner.cookie())).isNotEmpty();
            assertThat(jdbc.queryForObject("SELECT state FROM media_assets WHERE id = ?", String.class, id)).isEqualTo("STAGED");
            assertThat(successData(api("GET", "/api/me/profile", owner.cookie(), null, null)).path("email").stringValue()).isEqualTo("before@example.test");
        } finally { jdbc.execute("DROP TRIGGER reject_fixture_avatar"); }
    }

    @Test
    void publicImageNeedsCurrentOwnedVisibleCardReferencesAndNeverServesAvatars() throws Exception {
        var publisher = layoutOwner("MediaPublisherProbe");
        var outsider = layoutOwner("MediaPublisherOutsider");
        var jdbc = new JdbcTemplate(dataSource);
        String previous = publishingWorkspace(jdbc);
        try {
            assignPublishingFixture(jdbc, publisher);
            var config = Map.of("wanUrl", "https://example.test/");
            String first = cardId(createLink(publisher, 0, "图标关联一", null, config));
            String second = cardId(createLink(publisher, 1, "图标关联二", null, config));
            byte[] png = ImageFixture.raster("png", 24, 24);
            String icon = stageImage(publisher, "card_icon", "image/png", png).path("id").stringValue();
            String publicPath = "/api/public/assets/" + icon;
            assertError(get(publicPath), 404, "MEDIA_NOT_FOUND");
            // 仅测试基础设施的真实已绑定引用；链接图标编辑入口由后续卡片任务接入。
            jdbc.update("UPDATE media_assets SET state = 'BOUND', expires_at = NULL WHERE id = ?", icon);
            jdbc.update("UPDATE card_instances SET icon_asset_id = ? WHERE id IN (?, ?)", icon, first, second);
            assertError(get(publicPath), 404, "MEDIA_NOT_FOUND");
            successData(putLayout(publisher, 2, List.of(position(first, 0, 0, 6, 1)), List.of(), List.of()));
            jdbc.update("UPDATE card_instances SET is_public = TRUE WHERE id=?", first);
            assertError(get(publicPath), 404, "MEDIA_NOT_FOUND");
            var added = successData(putGuest(publisher, 0, List.of(temporaryPosition("a", 0, 0, 6, 1), temporaryPosition("b", 6, 0, 6, 1)),
                    List.of(newLink("a", "站点一"), newLink("b", "站点二")), List.of())).path("newCardIds");
            String a = added.path("a").stringValue(), b = added.path("b").stringValue();
            jdbc.update("UPDATE card_instances SET icon_asset_id=? WHERE id IN (?,?)", icon, a, b);
            assertError(get(publicPath), 404, "MEDIA_NOT_FOUND");
            jdbc.update("UPDATE media_assets SET workspace_id=? WHERE id=?", publishingWorkspace(jdbc), icon);
            assertThat(image(publicPath, null)).isNotEmpty();
            assertError(api("GET", "/api/assets/" + icon, outsider.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
            successData(putGuest(publisher, 1, List.of(position(b, 6, 0, 6, 1)), List.of(), List.of()));
            assertThat(image(publicPath, null)).isNotEmpty();
            var avatar = stageImage(publisher, "avatar", "image/png", png);
            String avatarId = avatar.path("id").stringValue();
            saveAvatar(publisher, avatarId, null);
            jdbc.update("UPDATE card_instances SET icon_asset_id = ? WHERE id = ?", avatarId, b);
            assertError(get("/api/public/assets/" + avatarId), 404, "MEDIA_NOT_FOUND");
            assertError(get(publicPath), 404, "MEDIA_NOT_FOUND");
        } finally {
            jdbc.update("UPDATE site_settings SET publishing_workspace_id = ? WHERE id = 1", previous);
            jdbc.update("UPDATE users SET role = 'MEMBER' WHERE id = ?", publisher.account().id());
        }
    }

    private HttpResponse<String> postImage(String cookie, String csrf, String purpose, String mime, HttpRequest.BodyPublisher contents)
            throws Exception {
        var request = HttpRequest.newBuilder(uri("/api/me/uploads?purpose=" + purpose)).timeout(Duration.ofSeconds(8)).header("Content-Type", mime);
        if (cookie != null) request.header("Cookie", cookie);
        if (csrf != null) request.header("X-CSRF-TOKEN", csrf);
        return client.send(request.POST(contents).build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode stageImage(CardOwner owner, String purpose, String mime, byte[] bytes) throws Exception {
        var response = postImage(owner.cookie(), owner.token(), purpose, mime, HttpRequest.BodyPublishers.ofByteArray(bytes));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return successData(response);
    }

    private JsonNode saveAvatar(CardOwner owner, String id, String email) throws Exception {
        var fields = json.createObjectNode();
        if (id == null) fields.putNull("avatarAssetId"); else fields.put("avatarAssetId", id);
        if (email != null) fields.put("email", email);
        return successData(api("PATCH", "/api/me/profile", owner.cookie(), owner.token(), fields.toString()));
    }

    private byte[] image(String path, String cookie) throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(8));
        if (cookie != null) request.header("Cookie", cookie);
        var response = client.send(request.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).contains("image/png");
        assertThat(response.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(response.body()).startsWith((byte) 137, (byte) 80, (byte) 78, (byte) 71);
        return response.body();
    }

    private static Path mediaFile(String id) { return STORAGE.resolve("media").resolve(id.substring(0, 1)).resolve(id + ".png"); }

    private static long managedFiles() throws IOException {
        try (var paths = Files.walk(STORAGE)) { return paths.filter(Files::isRegularFile).count(); }
    }

    @Test
    void separatesDefaultAndPersonalAppearanceAndRechecksAssetReferences() throws Exception {
        var admin = layoutOwner("AppearanceDefaultProbe");
        var a = layoutOwner("AppearanceOwnerProbe");
        var b = layoutOwner("AppearanceOtherProbe");
        var jdbc = new JdbcTemplate(dataSource);
        var prior = jdbc.queryForMap("SELECT display_name, logo_asset_id, CAST(options AS CHAR) AS saved_options, revision FROM site_appearance WHERE id=1");
        jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?", admin.account().id());
        try {
            assertError(get("/api/me/appearance"), 401, "UNAUTHENTICATED");
            assertError(api("GET", "/api/admin/appearance", a.cookie(), null, null), 403, "FORBIDDEN");
            var logo = stageImage(admin, "logo", "image/png", ImageFixture.raster("png", 64, 64));
            String logoId = logo.path("id").stringValue();
            var backgrounds = stageBackgrounds(admin, List.of(ImageFixture.raster("jpeg", 1800, 900), ImageFixture.webp(), ImageFixture.raster("png", 96, 64)));
            assertThat(backgrounds).hasSize(3);
            String first = backgrounds.getFirst(), second = backgrounds.get(1);
            assertError(get("/api/public/assets/" + first), 404, "MEDIA_NOT_FOUND");
            var desktop = jpeg("/api/assets/" + first, admin.cookie());
            var mobile = jpeg("/api/assets/" + first + "?variant=mobile", admin.cookie());
            assertThat(ImageIO.read(new ByteArrayInputStream(desktop)).getWidth()).isEqualTo(1600);
            assertThat(ImageIO.read(new ByteArrayInputStream(mobile)).getWidth()).isEqualTo(720);
            assertThat(desktop.length).isLessThanOrEqualTo(384 * 1024);
            assertThat(mobile.length).isLessThanOrEqualTo(192 * 1024);

            var defaults = json.createObjectNode().put("name", "公共默认").put("logoAssetId", logoId).put("mode", "fixed").put("fixedAssetId", second);
            defaults.putObject("icp").put("label", "站点 ICP").put("url", "https://example.test/icp");
            defaults.putObject("police").put("label", "站点公安").put("url", "https://example.test/police");
            defaults.set("imageIds", json.valueToTree(backgrounds));
            long revision = appearance(admin).path("revision").asLong();
            var saved = successData(saveAppearance(admin, true, revision, defaults));
            assertThat(saved.path("scope").stringValue()).isEqualTo("site");
            assertError(saveAppearance(admin, false, 0, defaults), 403, "APPEARANCE_FORBIDDEN");
            assertError(saveAppearance(b, true, revision, defaults), 403, "FORBIDDEN");
            assertError(saveAppearance(admin, true, revision, defaults), 409, "APPEARANCE_CONFLICT");
            var publicView = guest(null).path("appearance");
            assertThat(publicView.path("logoUrl").stringValue()).isEqualTo("/api/public/assets/" + logoId);
            assertThat(publicView.path("background").path("fixedAssetId").stringValue()).isEqualTo(second);
            assertThat(home(b).path("appearance")).isEqualTo(publicView);
            assertThat(jpeg("/api/public/assets/" + first, null)).isEqualTo(desktop);
            assertThat(image("/api/public/assets/" + logoId, null)).isNotEmpty();
            assertThat(successData(get("/api/site/public")).path("name").stringValue()).isEqualTo("公共默认");

            var personal = json.createObjectNode().put("name", "仅甲外观");
            personal.putArray("imageIds");
            personal.putObject("icp").put("label", "个人 ICP");
            personal.putObject("visibility").put("name", false).put("logo", false).put("filings", false);
            long layoutRevision = layout(a).path("revision").asLong();
            successData(saveAppearance(a, false, 0, personal));
            var own = home(a).path("appearance");
            assertThat(own.path("name").stringValue()).isEqualTo("仅甲外观");
            assertThat(own.path("logoUrl")).isEqualTo(publicView.path("logoUrl"));
            assertThat(own.path("filings").get(0).path("label").stringValue()).isEqualTo("个人 ICP");
            assertThat(own.path("filings").get(0).path("url").isNull()).isTrue();
            assertThat(own.path("filings").get(1)).isEqualTo(publicView.path("filings").get(1));
            assertThat(own.path("visibility")).isEqualTo(json.readTree("{\"name\":false,\"logo\":false,\"filings\":false}"));
            assertThat(home(a).path("viewer").path("siteName").stringValue()).isEqualTo("仅甲外观");
            assertThat(layout(a).path("appearance")).isEqualTo(own);
            assertThat(layout(a).path("revision").asLong()).isEqualTo(layoutRevision);
            assertThat(guest(a.cookie()).path("appearance")).isEqualTo(publicView);
            assertThat(home(b).path("appearance")).isEqualTo(publicView);

            var ownLogo = stageImage(a, "logo", "image/webp", ImageFixture.webp()).path("id").stringValue();
            var ownGallery = stageBackgrounds(a, List.of(ImageFixture.webp(), ImageFixture.raster("png", 32, 32)));
            personal.put("logoAssetId", ownLogo).put("mode", "fixed").put("fixedAssetId", ownGallery.getLast());
            personal.set("imageIds", json.valueToTree(ownGallery));
            assertError(saveAppearance(b, false, 0, personal), 404, "MEDIA_NOT_FOUND");
            successData(saveAppearance(a, false, 1, personal));
            assertThat(jpeg("/api/assets/" + ownGallery.getLast() + "?variant=mobile", a.cookie())).isNotEmpty();
            assertError(get("/api/public/assets/" + ownGallery.getLast()), 404, "MEDIA_NOT_FOUND");
            assertError(api("GET", "/api/assets/" + ownLogo, b.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
            assertThat(guest(a.cookie()).path("appearance")).isEqualTo(publicView);
            personal.set("imageIds", json.valueToTree(List.of(ownGallery.getFirst())));
            successData(saveAppearance(a, false, 2, personal));
            assertThat(home(a).path("appearance").path("background").path("fixedAssetId").stringValue()).isEqualTo(ownGallery.getFirst());
            assertError(api("GET", "/api/assets/" + ownGallery.getLast(), a.cookie(), null, null), 404, "MEDIA_NOT_FOUND");

            defaults.put("mode", "rotation").put("intervalSeconds", 5);
            defaults.putObject("police").put("label", "新默认公安").put("url", "https://example.test/new");
            defaults.remove("logoAssetId");
            successData(saveAppearance(admin, true, revision + 1, defaults));
            assertError(get("/api/public/assets/" + logoId), 404, "MEDIA_NOT_FOUND");
            assertThat(home(a).path("appearance").path("filings").get(1).path("label").stringValue()).isEqualTo("新默认公安");
            successData(saveAppearance(a, false, 3, json.createObjectNode().set("imageIds", json.createArrayNode())));
            assertThat(home(a).path("appearance")).isEqualTo(guest(null).path("appearance"));
            assertThat(home(a).path("appearance").path("background").path("mode").stringValue()).isEqualTo("rotation");
            assertError(api("GET", "/api/assets/" + ownLogo, a.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
            assertThat(layout(a).path("revision").asLong()).isEqualTo(layoutRevision);
        } finally {
            jdbc.update("DELETE FROM appearance_gallery WHERE scope_key='site'");
            jdbc.update("UPDATE site_appearance SET display_name=?,logo_asset_id=?,options=?,revision=? WHERE id=1",
                    prior.get("display_name"), prior.get("logo_asset_id"), prior.get("saved_options"), prior.get("revision"));
            jdbc.update("UPDATE users SET role='MEMBER' WHERE id=?", admin.account().id());
        }
    }

    @Test
    void rejectsPartialBatchesAndRollsBackMediaBindingIfGalleryWritesFail() throws Exception {
        var owner = layoutOwner("AppearanceBatchProbe");
        var jdbc = new JdbcTemplate(dataSource);
        byte[] png = ImageFixture.raster("png", 96, 64);
        long before = managedFiles();
        var broken = postBackgrounds(owner, List.of(png, new byte[] {1, 2, 3}));
        assertError(broken, 415, "INVALID_IMAGE_FORMAT");
        assertThat(managedFiles()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets WHERE workspace_id=?", Long.class, owner.account().workspaceId())).isZero();
        var images = stageBackgrounds(owner, List.of(png, ImageFixture.webp()));
        var draft = json.createObjectNode().put("name", "测试图库").put("mode", "random");
        draft.set("imageIds", json.valueToTree(images));
        var unsafe = draft.deepCopy();
        unsafe.putObject("icp").put("label", "号码").put("url", "javascript:void(0)");
        assertError(saveAppearance(owner, false, 0, unsafe), 422, "INVALID_APPEARANCE");
        assertError(saveAppearance(owner, false, 0, draft.deepCopy().put("workspaceId", "forbidden")), 400, "INVALID_REQUEST");
        jdbc.execute("""
                CREATE TRIGGER reject_gallery_fixture BEFORE INSERT ON appearance_gallery FOR EACH ROW
                BEGIN
                    IF NEW.scope_key = '%s' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'test gallery write failure'; END IF;
                END
                """.formatted(owner.account().workspaceId()));
        try {
            assertError(saveAppearance(owner, false, 0, draft), 503, "DATABASE_UNAVAILABLE");
            assertThat(appearance(owner).path("revision").asLong()).isZero();
            assertThat(appearance(owner).path("config").path("imageIds").size()).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM media_assets WHERE workspace_id=? AND state='STAGED'", Long.class,
                    owner.account().workspaceId())).isEqualTo(2L);
        } finally { jdbc.execute("DROP TRIGGER reject_gallery_fixture"); }
        successData(saveAppearance(owner, false, 0, draft));
        assertThat(home(owner).path("appearance").path("background").path("mode").stringValue()).isEqualTo("random");
    }

    private JsonNode appearance(CardOwner owner) throws Exception {
        return successData(api("GET", "/api/me/appearance", owner.cookie(), null, null));
    }

    private HttpResponse<String> saveAppearance(CardOwner owner, boolean site, long revision, JsonNode config) throws Exception {
        return api("PUT", "/api/" + (site ? "admin" : "me") + "/appearance", owner.cookie(), owner.token(),
                json.writeValueAsString(Map.of("baseRevision", revision, "config", config)));
    }

    private HttpResponse<String> postBackgrounds(CardOwner owner, List<byte[]> files) throws Exception {
        var raw = new java.io.ByteArrayOutputStream();
        try (var data = new java.io.DataOutputStream(raw)) {
            data.writeByte(files.size());
            for (var file : files) { data.writeInt(file.length); data.write(file); }
        }
        var request = HttpRequest.newBuilder(uri("/api/me/uploads/backgrounds")).timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/octet-stream").header("Cookie", owner.cookie())
                .header("X-CSRF-TOKEN", owner.token()).POST(HttpRequest.BodyPublishers.ofByteArray(raw.toByteArray()));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private List<String> stageBackgrounds(CardOwner owner, List<byte[]> files) throws Exception {
        var response = postBackgrounds(owner, files);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        var ids = new ArrayList<String>();
        for (var image : successData(response)) ids.add(image.path("id").stringValue());
        return ids;
    }

    private byte[] jpeg(String path, String cookie) throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(8));
        if (cookie != null) request.header("Cookie", cookie);
        var response = client.send(request.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).contains("image/jpeg");
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        return response.body();
    }

    @Test
    void variantListingIsAtomicAndOnlyRestrictsNewCardsAndSwitches() throws Exception {
        var admin = layoutOwner("TemplateAdmin");
        var user = layoutOwner("TemplateOwner");
        var jdbc = new JdbcTemplate(dataSource);
        String previous = publishingWorkspace(jdbc);
        try {
            assignPublishingFixture(jdbc, admin);
            assertError(patchTemplate(admin, "clock.world", Map.of("baseRevision", 0, "defaultStyle", "digital")), 422, "INVALID_PLUGIN_DEFAULTS");
            assertError(patchTemplate(admin, "weather.current", Map.of("baseRevision", 0, "defaultConfig", Map.of("city", "上海"))),
                    422, "INVALID_PLUGIN_DEFAULTS");
            var world = successData(patchTemplate(admin, "clock.world", Map.of("baseRevision", 0, "recommended", true,
                    "sortOrder", 5, "defaultWidth", 11, "defaultAppearance", Map.of("opacity", 0.8),
                    "defaultConfig", Map.of("cities", List.of("london")))));
            assertThat(world.path("template").path("templateId").stringValue()).isEqualTo("clock.world");
            var cards = List.of(Map.of("clientId", "a", "type", "clock", "style", "world", "title", "跨时区", "config", Map.of()),
                    Map.of("clientId", "b", "type", "clock", "style", "clear", "title", "本地", "config", Map.of()));
            var positions = List.of(temporaryPosition("a", 0, 0, 9, 3), temporaryPosition("b", 9, 0, 5, 1));
            var ids = successData(putLayout(user, 0, positions, cards, List.of())).path("newCardIds");
            String a = ids.path("a").stringValue(), b = ids.path("b").stringValue();
            var saved = successData(api("GET", "/api/me/cards/" + a, user.cookie(), null, null)).path("card");
            assertThat(saved.path("config").path("cities").get(0).stringValue()).isEqualTo("london");
            assertThat(saved.path("appearance").path("opacity").asDouble()).isEqualTo(0.8);
            var switchToWorld = Map.of("cardId", b, "style", "world");
            var placed = List.of(position(a, 0, 0, 9, 3), position(b, 9, 0, 5, 1));
            assertError(putLayout(user, 1, placed, List.of(), List.of(switchToWorld)), 422, "GRID_MIN_SIZE");
            var batchPath = "/api/admin/plugins/listing";
            for (int rev : List.of(0, 1)) {
                var request = json.writeValueAsString(Map.of("listed", false, "confirm", true, "items", List.of(
                        Map.of("templateId", "clock.analog", "baseRevision", 0),
                        Map.of("templateId", "clock.world", "baseRevision", rev))));
                assertError(api("PUT", batchPath, user.cookie(), user.token(), request), 403, "FORBIDDEN");
                var response = api("PUT", batchPath, admin.cookie(), admin.token(), request);
                if (rev == 0) {
                    assertError(response, 409, "PLUGIN_CATALOG_CONFLICT");
                    assertThat(jdbc.queryForObject("SELECT listed FROM plugin_catalog WHERE type='clock.analog'", Boolean.class)).isTrue();
                } else assertThat(successData(response).size()).isEqualTo(2);
            }
            var available = successData(api("GET", "/api/me/plugins", user.cookie(), null, null));
            assertThat(available.size()).isEqualTo(18);
            assertThat(available.toString()).contains("clock.clear").doesNotContain("clock.world", "clock.analog");
            assertError(putGuest(admin, 0, positions, cards, List.of()), 409, "PLUGIN_NOT_LISTED");
            assertError(putLayout(user, 1, placed, List.of(), List.of(switchToWorld)), 409, "PLUGIN_NOT_LISTED");
            assertError(api("PATCH", "/api/me/cards/" + b, user.cookie(), user.token(),
                    json.writeValueAsString(Map.of("baseRevision", 1, "style", "world"))), 409, "PLUGIN_NOT_LISTED");
            // 模拟升级前小于现行下限的世界时钟。即使已下架，也能保持原尺寸移动和编辑。
            jdbc.update("UPDATE layout_items SET w=4,h=1 WHERE card_id=?", a);
            var legacy = List.of(position(a, 1, 0, 4, 1), position(b, 9, 0, 5, 1));
            successData(putLayout(user, 1, legacy, List.of(), List.of(Map.of("cardId", a, "style", "world", "title", "保留原款"))));
            assertThat(home(user).toString()).contains("保留原款");
            successData(putLayout(user, 2, placed, List.of(), List.of(Map.of("cardId", a, "style", "digital"))));
        } finally {
            jdbc.update("UPDATE site_settings SET publishing_workspace_id = ? WHERE id = 1", previous);
            jdbc.update("UPDATE plugin_catalog SET listed=TRUE, revision=0, default_config=NULL, default_appearance=NULL, "
                    + "recommended=FALSE, default_width=NULL, sort_order=IF(type='clock.world',30,10) WHERE type IN ('clock.world','clock.analog')");
            jdbc.update("UPDATE users SET role='MEMBER' WHERE id=?", admin.account().id());
        }
    }

    @Test
    void changesOnlyCompiledTemplateDefaultsAndAuditsTheOperationWithoutLeakingInput() throws Exception {
        var admin = layoutOwner("CatalogDefaultsAdmin");
        var owner = layoutOwner("CatalogDefaultsOwner");
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?", admin.account().id());
        try {
            assertError(get("/api/admin/plugins"), 401, "UNAUTHENTICATED");
            assertError(api("GET", "/api/admin/plugins", owner.cookie(), null, null), 403, "FORBIDDEN");
            assertError(patchTemplate(owner, "link", Map.of("baseRevision", 0, "name", "越权名称")), 403, "FORBIDDEN");
            assertError(listPlugin(owner, 0, false, true), 403, "FORBIDDEN");
            var previous = adminPlugin(admin);
            long revision = previous.path("revision").asLong();
            assertThat(previous.path("template").path("type").stringValue()).isEqualTo("link");
            assertThat(previous.path("template").path("configVersion").asInt()).isOne();
            assertThat(previous.path("template").path("releaseVersion").stringValue()).isEqualTo("1.0.0");
            assertThat(previous.path("listed").asBoolean()).isTrue();
            assertError(patchTemplate(admin, "link", Map.of("baseRevision", revision, "type", "not-configurable")), 400, "INVALID_REQUEST");
            assertError(patchTemplate(admin, "not-installed-fixture", Map.of("baseRevision", 0, "name", "未编译类型")), 400, "UNSUPPORTED_CARD_TYPE");
            assertError(patchTemplate(admin, "link", Map.of("baseRevision", revision, "defaultWidth", 3)), 422, "INVALID_PLUGIN_DEFAULTS");
            assertError(patchTemplate(admin, "link", Map.of("baseRevision", revision, "defaultHeight", 2401)), 422, "INVALID_PLUGIN_DEFAULTS");
            assertError(patchTemplate(admin, "link", Map.of("baseRevision", revision, "defaultStyle", "invalid-fixture-style")), 422, "INVALID_PLUGIN_DEFAULTS");
            assertThat(adminPlugin(admin)).isEqualTo(previous);

            String old = cardId(createLink(owner, 0, "已有卡片", null, Map.of("wanUrl", "https://example.test/old")));
            successData(putLayout(owner, 1, List.of(position(old, 0, 0, 6, 1)), List.of(), List.of()));
            var saved = successData(patchTemplate(admin, "link", Map.of("baseRevision", revision, "name", "家庭入口",
                    "description", "内部说明审计测试标记", "defaultStyle", "soft", "defaultWidth", 9, "defaultHeight", 2)));
            assertThat(saved.path("revision").asLong()).isEqualTo(revision + 1);
            var memberTemplates = successData(api("GET", "/api/me/plugins", owner.cookie(), null, null));
            JsonNode memberTemplate = null;
            for (JsonNode template : memberTemplates) {
                if ("link".equals(template.path("type").stringValue())) memberTemplate = template;
            }
            assertThat(memberTemplate).isEqualTo(saved.path("template"));
            assertThat(memberTemplate.path("defaultSize")).isEqualTo(json.readTree("{\"w\":9,\"h\":2}"));
            assertThat(home(owner).path("layout").path("items").get(0)).isEqualTo(json.valueToTree(position(old, 0, 0, 6, 1)));
            assertThat(home(owner).path("cards").get(0).path("style").stringValue()).isEqualTo("light");
            assertThat(layout(owner).path("revision").asLong()).isEqualTo(2);
            var added = createLink(owner, 2, "使用当前模板", null, Map.of("wanUrl", "https://example.test/new"));
            assertThat(added.path("style").stringValue()).isEqualTo("soft");
            assertThat(added.path("title").stringValue()).isEqualTo("使用当前模板");
            assertError(patchTemplate(admin, "link", Map.of("baseRevision", revision, "name", "旧表单名称")), 409, "PLUGIN_CATALOG_CONFLICT");
            var clearedField = new java.util.HashMap<String, Object>();
            clearedField.put("baseRevision", revision + 1);
            clearedField.put("defaultHeight", null);
            var cleared = successData(patchTemplate(admin, "link", clearedField));
            assertThat(cleared.path("template").path("defaultSize")).isEqualTo(json.readTree("{\"w\":9,\"h\":1}"));
            assertThat(DatabaseMigration.migrate(dataSource).migrationsExecuted).isZero();
            assertThat(adminPlugin(admin)).isEqualTo(cleared);
            String audit = api("GET", "/api/admin/audit?size=100", admin.cookie(), null, null).body();
            assertThat(audit).contains("PLUGIN_DEFAULTS_UPDATE", "\"targetPluginType\":\"link\"", "INVALID_PLUGIN_DEFAULTS", "PLUGIN_CATALOG_CONFLICT")
                    .doesNotContain("内部说明审计测试标记", "越权名称", "not-installed-fixture", "invalid-fixture-style");
        } finally {
            resetCatalog(jdbc);
            jdbc.update("UPDATE users SET role='MEMBER' WHERE id=?", admin.account().id());
        }
    }

    @Test
    void delistingStopsAllNewInstancesButPreservesExistingPrivateAndPublishedCards() throws Exception {
        var publisher = layoutOwner("CatalogPublishAdmin");
        var owner = layoutOwner("CatalogExistingOwner");
        var jdbc = new JdbcTemplate(dataSource);
        String previousScope = publishingWorkspace(jdbc);
        try {
            assignPublishingFixture(jdbc, publisher);
            long rev = adminPlugin(publisher).path("revision").asLong();
            var configured = successData(patchTemplate(publisher, "link", Map.of("baseRevision", rev, "defaultStyle", "dark", "defaultWidth", 8)));
            rev = configured.path("revision").asLong();
            var layout = successData(putGuest(publisher, 0, List.of(temporaryPosition("public", 0, 0, 8, 1)),
                    List.of(Map.of("clientId", "public", "type", "link", "title", "原有公开卡片", "config", Map.of("wanUrl", "https://example.test/"))), List.of()));
            String pub = layout.path("newCardIds").path("public").stringValue();
            String own = cardId(createLink(owner, 0, "原有私人卡片", "light", Map.of("wanUrl", "https://example.test/private")));
            successData(putLayout(owner, 1, List.of(position(own, 0, 0, 6, 1)), List.of(), List.of()));
            var previousPublic = guest(null);
            assertThat(previousPublic.toString()).contains(pub, "原有公开卡片");
            assertError(listPlugin(publisher, rev, false, false), 400, "PLUGIN_CONFIRM_REQUIRED");
            assertThat(adminPlugin(publisher).path("listed").asBoolean()).isTrue();
            var removed = successData(listPlugin(publisher, rev, false, true));
            assertThat(removed.path("listed").asBoolean()).isFalse();
            rev = removed.path("revision").asLong();
            for (var user : List.of(publisher, owner)) {
                // 链接下架后，时钟、搜索框和天气仍可用。
                var remaining = successData(api("GET", "/api/me/plugins", user.cookie(), null, null));
                assertThat(remaining.size()).isEqualTo(19);
                assertThat(remaining.get(0).path("type").stringValue()).isEqualTo("clock");
                assertThat(remaining.get(10).path("type").stringValue()).isEqualTo("search");
                assertThat(remaining.get(11).path("type").stringValue()).isEqualTo("weather");
                assertError(postLink(user, 1, "旧新增表单", Map.of("wanUrl", "https://example.test/") ), 409, "PLUGIN_NOT_LISTED");
            }
            var previousOwnerLayout = layout(owner);
            assertError(putLayout(owner, 2, List.of(position(own, 6, 0, 6, 1), temporaryPosition("new", 12, 0, 6, 1)),
                    List.of(newLink("new", "未保存的新卡")), List.of(Map.of("cardId", own, "title", "不得部分写入"))), 409, "PLUGIN_NOT_LISTED");
            assertThat(layout(owner)).isEqualTo(previousOwnerLayout);
            assertThat(previousOwnerLayout.path("installed").get(0).path("type").stringValue()).isEqualTo("link");
            var listedOwnerCards = successData(api("GET", "/api/me/cards?type=link", owner.cookie(), null, null));
            assertThat(listedOwnerCards.path("installed").get(0).path("defaultSize").path("w").asInt()).isEqualTo(6);
            assertThat(listedOwnerCards.path("items").get(0).path("id").stringValue()).isEqualTo(own);
            assertThat(guest(null)).isEqualTo(previousPublic);
            successData(api("PATCH", "/api/me/cards/" + own, owner.cookie(), owner.token(), "{\"baseRevision\":2,\"title\":\"已有卡片仍可编辑\"}"));
            successData(putLayout(owner, 3, List.of(), List.of(), List.of()));
            successData(putLayout(owner, 4, List.of(position(own, 1, 1, 6, 1)), List.of(), List.of()));
            assertThat(home(owner).toString()).contains(own, "已有卡片仍可编辑");
            successData(putGuest(publisher, 1, List.of(position(pub, 2, 1, 8, 1)), List.of(), List.of()));
            assertThat(guest(null).path("layout").path("items")).isEqualTo(json.valueToTree(List.of(position(pub, 2, 1, 8, 1))));
            var restored = successData(listPlugin(publisher, rev, true, false));
            assertThat(restored.path("template")).isEqualTo(configured.path("template"));
            assertThat(restored.path("listed").asBoolean()).isTrue();
            var after = createLink(owner, 5, "恢复后可新建", null, Map.of("wanUrl", "https://example.test/new"));
            assertThat(after.path("style").stringValue()).isEqualTo("dark");
            var audit = api("GET", "/api/admin/audit?size=100", publisher.cookie(), null, null).body();
            assertThat(audit).contains("PLUGIN_DELIST", "PLUGIN_RELIST", "PLUGIN_CONFIRM_REQUIRED", "\"targetPluginType\":\"link\"");
        } finally {
            resetCatalog(jdbc);
            jdbc.update("UPDATE site_settings SET publishing_workspace_id=? WHERE id=1", previousScope);
            jdbc.update("UPDATE users SET role='MEMBER' WHERE id=?", publisher.account().id());
        }
    }

    @Test
    void locksCatalogReadsThroughCreationAndRollsBackListingWhenAuditFails() throws Exception {
        var admin = layoutOwner("CatalogLockAdmin");
        var member = layoutOwner("CatalogLockMember");
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?", admin.account().id());
        try {
            long rev = adminPlugin(admin).path("revision").asLong();
            jdbc.execute("""
                    CREATE TRIGGER catalog_audit_fixture BEFORE INSERT ON admin_audit FOR EACH ROW
                    BEGIN
                        IF NEW.actor_user_id='%s' AND NEW.action='PLUGIN_DELIST' AND NEW.outcome='SUCCESS'
                        THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test audit failure'; END IF;
                    END
                    """.formatted(admin.account().id()));
            try {
                assertError(listPlugin(admin, rev, false, true), 503, "DATABASE_UNAVAILABLE");
                assertThat(adminPlugin(admin).path("listed").asBoolean()).isTrue();
                assertThat(adminPlugin(admin).path("revision").asLong()).isEqualTo(rev);
            } finally { jdbc.execute("DROP TRIGGER catalog_audit_fixture"); }

            // 持有目录排他锁时，真实新增请求须等锁释放后才能读取上架状态，不能用旧快照继续创建。
            try (var worker = Executors.newSingleThreadExecutor()) {
                var waiting = new TransactionTemplate(transactions).execute(status -> {
                    jdbc.update("UPDATE plugin_catalog SET listed=FALSE WHERE type='link'");
                    var attempt = worker.submit(() -> postLink(member, 0, "并发旧表单", Map.of("wanUrl", "https://example.test/")));
                    org.assertj.core.api.Assertions.assertThatThrownBy(() -> attempt.get(450, TimeUnit.MILLISECONDS))
                            .isInstanceOf(java.util.concurrent.TimeoutException.class);
                    return attempt;
                });
                assertThat(waiting).isNotNull();
                assertError(waiting.get(5, TimeUnit.SECONDS), 409, "PLUGIN_NOT_LISTED");
            }
            assertThat(layout(member).path("cards").size()).isZero();
        } finally {
            resetCatalog(jdbc);
            jdbc.update("UPDATE users SET role='MEMBER' WHERE id=?", admin.account().id());
        }
    }

    private JsonNode adminPlugin(CardOwner admin) throws Exception {
        var items = successData(api("GET", "/api/admin/plugins", admin.cookie(), null, null));
        assertThat(items.size()).isEqualTo(20);
        JsonNode link = null;
        for (JsonNode item : items) {
            if ("link".equals(item.path("template").path("type").stringValue())) link = item;
        }
        assertThat(link).isNotNull();
        return link;
    }

    private HttpResponse<String> patchTemplate(CardOwner owner, String type, Map<String, Object> patch) throws Exception {
        return api("PATCH", "/api/admin/plugins/" + type, owner.cookie(), owner.token(), json.writeValueAsString(patch));
    }

    private HttpResponse<String> listPlugin(CardOwner owner, long revision, boolean listed, boolean confirm) throws Exception {
        return api("PUT", "/api/admin/plugins/link/listing", owner.cookie(), owner.token(),
                json.writeValueAsString(Map.of("baseRevision", revision, "listed", listed, "confirm", confirm)));
    }

    private static void resetCatalog(JdbcTemplate jdbc) {
        // 测试库只有一个已编译类型，复位其运营覆盖，不影响其他用例的默认夹具。
        jdbc.update("""
                UPDATE plugin_catalog SET listed=TRUE, name_override=NULL, description_override=NULL,
                    default_style=NULL, default_width=NULL, default_height=NULL, revision=0 WHERE type='link'
                """);
    }

    @Test
    void transfersOnlyOwnSavedNavigationWithDeduplicatedIconsEvenWhenUnlisted() throws Exception {
        var source = layoutOwner("BackupSourceProbe");
        var target = layoutOwner("BackupTargetProbe");
        var jdbc = new JdbcTemplate(dataSource);
        String originalPublishing = publishingWorkspace(jdbc);
        try {
            assignPublishingFixture(jdbc, source);
            successData(putGuest(source, 0, List.of(temporaryPosition("g", 0, 0, 6, 1)),
                    List.of(newLink("g", "独立访客内容")), List.of()));
            var publicBefore = guest(null);
            String first = cardId(createLink(source, 0, "导出的私人服务", "dark",
                    Map.of("lanUrl", "http://source-lan.test/service", "wanUrl", "https://public.test/")));
            String second = cardId(createLink(source, 1, "未放置备份", "soft", Map.of("wanUrl", "https://unplaced.test/")));
            successData(putLayout(source, 2, List.of(position(first, 17, 4, 6, 2)), List.of(), List.of()));
            byte[] png = ImageFixture.raster("png", 40, 30);
            String originalIcon = stageImage(source, "card_icon", "image/png", png).path("id").stringValue();
            jdbc.update("UPDATE media_assets SET state='BOUND', expires_at=NULL WHERE id=?", originalIcon);
            jdbc.update("UPDATE card_instances SET icon_asset_id=? WHERE id IN (?,?)", originalIcon, first, second);
            assertThat(guest(null).path("cards").size()).isOne();

            byte[] bytes = downloadBackup(source);
            var exported = json.readTree(bytes);
            assertThat(exported.path("format").stringValue()).isEqualTo("webstation-workspace");
            assertThat(exported.path("formatVersion").asInt()).isOne();
            assertThat(exported.path("columns").asInt()).isEqualTo(24);
            assertThat(exported.path("cards").size()).isEqualTo(2);
            assertThat(exported.path("layout").size()).isOne();
            assertThat(exported.path("assets").size()).isOne();
            assertThat(exported.path("cards").get(0).path("iconRef")).isEqualTo(exported.path("cards").get(1).path("iconRef"));
            assertThat(exported.toString()).contains("http://source-lan.test/service").doesNotContain(source.account().username(),
                    source.account().id(), source.account().workspaceId(), first, second, originalIcon, "viewer", "isPublic", "avatar", "appearance", "code");
            assertError(get("/api/me/exports/workspace"), 401, "UNAUTHENTICATED");

            String originalTargetCard = cardId(createLink(target, 0, "目标旧数据", "light", Map.of("wanUrl", "https://old.test/")));
            var avatar = stageImage(target, "avatar", "image/png", png).path("id").stringValue();
            saveAvatar(target, avatar, "destination@example.test");
            var appearance = json.createObjectNode().put("name", "导入不改此外观");
            appearance.putArray("imageIds");
            successData(saveAppearance(target, false, 0, appearance));
            var profile = successData(api("GET", "/api/me/profile", target.cookie(), null, null));
            var targetAppearance = home(target).path("appearance");
            var previous = layout(target);
            long catalogRevision = adminPlugin(source).path("revision").asLong();
            successData(listPlugin(source, catalogRevision, false, true));

            var preview = previewBackupOk(target, bytes);
            String job = preview.path("id").stringValue();
            assertThat(preview.path("cardCount").asInt()).isEqualTo(2);
            assertThat(preview.path("placedCount").asInt()).isOne();
            assertThat(preview.path("unplacedCount").asInt()).isOne();
            assertThat(preview.path("iconCount").asInt()).isOne();
            assertThat(preview.path("replaceCardCount").asInt()).isOne();
            assertThat(layout(target)).isEqualTo(previous);
            assertError(commitBackup(source, job, true), 404, "IMPORT_NOT_FOUND");
            assertError(commitBackup(target, job, false), 400, "IMPORT_CONFIRM_REQUIRED");

            JsonNode complete;
            try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
                var one = workers.submit(() -> commitBackup(target, job, true));
                var two = workers.submit(() -> commitBackup(target, job, true));
                complete = successData(one.get(10, TimeUnit.SECONDS));
                assertThat(successData(two.get(10, TimeUnit.SECONDS))).isEqualTo(complete);
            }
            assertThat(complete.path("revision").asLong()).isEqualTo(previous.path("revision").asLong() + 1);
            var saved = layout(target);
            assertThat(saved.path("cards").size()).isEqualTo(2);
            for (var card : saved.path("cards")) {
                assertThat(card.path("isPublic").asBoolean()).isFalse();
                assertThat(cardId(card)).isNotIn(first, second, originalTargetCard);
            }
            var position = saved.path("layout").path("items").get(0);
            assertThat(position).isEqualTo(json.valueToTree(position(position.path("cardId").stringValue(), 17, 4, 6, 2)));
            assertThat(home(target).path("cards").get(0).path("style").stringValue()).isEqualTo("dark");
            assertThat(home(target).path("appearance")).isEqualTo(targetAppearance);
            assertThat(successData(api("GET", "/api/me/profile", target.cookie(), null, null))).isEqualTo(profile);
            assertThat(layout(target).toString()).doesNotContain("目标旧数据");
            String newIcon = jdbc.queryForObject("SELECT DISTINCT icon_asset_id FROM card_instances WHERE workspace_id=?", String.class, target.account().workspaceId());
            assertThat(newIcon).isNotBlank().isNotEqualTo(originalIcon);
            assertThat(image("/api/assets/" + newIcon, target.cookie())).isNotEmpty();
            assertError(api("GET", "/api/assets/" + originalIcon, target.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
            assertThat(backupStage(job)).doesNotExist();
            // 成功结果幂等，哪怕之后工作区修订再次变化也不会恢复第二次。
            successData(putLayout(target, complete.path("revision").asLong(), List.of(), List.of(), List.of()));
            assertThat(successData(commitBackup(target, job, true))).isEqualTo(complete);
            assertThat(layout(target).path("layout").path("items").size()).isZero();

            // 管理员恢复个人备份不改变访客页。
            String sourceJob = previewBackupOk(source, bytes).path("id").stringValue();
            successData(commitBackup(source, sourceJob, true));
            assertThat(guest(null)).isEqualTo(publicBefore);
            assertError(api("GET", "/api/assets/" + originalIcon, source.cookie(), null, null), 404, "MEDIA_NOT_FOUND");
            assertThat(mediaFile(originalIcon)).doesNotExist();
        } finally {
            resetCatalog(jdbc);
            jdbc.update("UPDATE site_settings SET publishing_workspace_id=? WHERE id=1", originalPublishing);
            jdbc.update("UPDATE users SET role='MEMBER' WHERE id=?", source.account().id());
        }
    }

    @Test
    void rejectsUnsupportedOrChangedBackupsAndNeverChangesTargetDuringPreview() throws Exception {
        var owner = layoutOwner("BackupValidationProbe");
        var before = layout(owner);
        String good = """
                {"format":"webstation-workspace","formatVersion":1,"columns":24,"cards":[
                  {"ref":"a","type":"link","configVersion":1,"title":"恢复目标","style":"light","config":{"wanUrl":"https://valid.test/"}},
                  {"ref":"b","type":"link","configVersion":1,"title":"恢复目标二","style":"soft","config":{"lanUrl":"http://private.test/"}}
                ],"layout":[{"cardRef":"a","x":0,"y":0,"w":6,"h":1},{"cardRef":"b","x":6,"y":0,"w":6,"h":1}]}
                """;
        assertError(previewBackup(owner, good.replace("\"columns\":24", "\"columns\":24,\"columns\":24")), 400, "BACKUP_INVALID_JSON");
        assertError(previewBackup(owner, good + " {}"), 400, "BACKUP_INVALID_JSON");
        assertError(previewBackup(owner, good.replace("\"columns\":24", "\"columns\":12")), 422, "BACKUP_UNSUPPORTED_FORMAT");
        assertError(previewBackup(owner, good.replace("\"configVersion\":1", "\"configVersion\":2")), 422, "BACKUP_UNSUPPORTED_PLUGIN");
        assertError(previewBackup(owner, good.replace("\"type\":\"link\"", "\"type\":\"not-bundled\"")), 422, "BACKUP_UNSUPPORTED_PLUGIN");
        assertError(previewBackup(owner, good.replace("\"title\":\"恢复目标\"", "\"isPublic\":true,\"title\":\"恢复目标\"")),
                422, "BACKUP_INVALID_DOCUMENT");
        assertError(previewBackup(owner, good.replace("https://valid.test/", "javascript:void(0)")), 400, "INVALID_CARD_URL");
        assertError(previewBackup(owner, good.replace("\"x\":6", "\"x\":1")), 422, "GRID_OVERLAP");
        assertError(previewBackup(owner, good.replace("\"x\":6", "\"x\":23")), 422, "GRID_BOUNDS");
        assertError(previewBackup(owner, good.replace("\"cardRef\":\"b\"", "\"cardRef\":\"missing\"")), 422, "BACKUP_INVALID_DOCUMENT");
        String badIcon = json.writeValueAsString(iconArchive("错误图标测试", Base64.getEncoder().encodeToString(new byte[] {1, 2, 3})));
        assertError(previewBackup(owner, badIcon), 422, "BACKUP_INVALID_ICON");
        assertThat(layout(owner)).isEqualTo(before);

        String old = successData(previewBackup(owner, good)).path("id").stringValue();
        String tampered = successData(previewBackup(owner, good)).path("id").stringValue();
        assertError(commitBackup(owner, old, true), 404, "IMPORT_NOT_FOUND");
        assertThat(backupStage(old)).doesNotExist();
        byte[] modified = Files.readAllBytes(backupStage(tampered));
        modified[modified.length - 2] ^= 1;
        Files.write(backupStage(tampered), modified);
        assertError(commitBackup(owner, tampered, true), 409, "IMPORT_PAYLOAD_CHANGED");
        String expired = successData(previewBackup(owner, good)).path("id").stringValue();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE import_jobs SET expires_at=DATE_SUB(CURRENT_TIMESTAMP(6), INTERVAL 1 SECOND) WHERE id=?", expired);
        assertError(commitBackup(owner, expired, true), 410, "IMPORT_EXPIRED");
        importCleanup.sweep();
        assertThat(backupStage(expired)).doesNotExist();
        assertThat(layout(owner)).isEqualTo(before);
        String stale = successData(previewBackup(owner, good)).path("id").stringValue();
        var typed = createLink(owner, 0, "预检后新增", "light", Map.of("wanUrl", "https://recent.test/"));
        assertError(commitBackup(owner, stale, true), 409, "REVISION_CONFLICT");
        assertThat(layout(owner).path("cards").get(0).path("id")).isEqualTo(typed.path("id"));
    }

    @Test
    void rollsBackOldCardsAndIconFilesAndAllowsRetryAfterAWriteFailure() throws Exception {
        var owner = layoutOwner("BackupRollbackProbe");
        var jdbc = new JdbcTemplate(dataSource);
        String old = cardId(createLink(owner, 0, "回滚保留旧卡", null, Map.of("wanUrl", "https://old.test/")));
        byte[] png = ImageFixture.raster("png", 31, 27);
        String icon = stageImage(owner, "card_icon", "image/png", png).path("id").stringValue();
        jdbc.update("UPDATE media_assets SET state='BOUND',expires_at=NULL WHERE id=?", icon);
        jdbc.update("UPDATE card_instances SET icon_asset_id=? WHERE id=?", icon, old);
        var before = layout(owner);
        String body = json.writeValueAsString(iconArchive("恢复的新卡", Base64.getEncoder().encodeToString(png)));
        String job = successData(previewBackup(owner, body)).path("id").stringValue();
        long files = managedFiles();
        jdbc.execute("""
                CREATE TRIGGER reject_restore_layout BEFORE INSERT ON layout_items FOR EACH ROW
                BEGIN
                    IF NEW.workspace_id='%s' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='fixture failure'; END IF;
                END
                """.formatted(owner.account().workspaceId()));
        try {
            assertError(commitBackup(owner, job, true), 503, "DATABASE_UNAVAILABLE");
            assertThat(layout(owner)).isEqualTo(before);
            assertThat(managedFiles()).isEqualTo(files);
            assertThat(image("/api/assets/" + icon, owner.cookie())).isNotEmpty();
            assertThat(backupStage(job)).exists();
            assertThat(jdbc.queryForObject("SELECT state FROM import_jobs WHERE id=?", String.class, job)).isEqualTo("PREVIEWED");
        } finally { jdbc.execute("DROP TRIGGER reject_restore_layout"); }
        assertThat(successData(commitBackup(owner, job, true)).path("cardCount").asInt()).isOne();
        assertThat(layout(owner).toString()).contains("恢复的新卡").doesNotContain(old, "回滚保留旧卡");
        assertThat(mediaFile(icon)).doesNotExist();
        assertThat(backupStage(job)).doesNotExist();
    }

    @Test
    void canRestoreAnActualExportAtBothTheCardAndCanonicalByteLimits() throws Exception {
        var source = layoutOwner("BackupLimitSource");
        var target = layoutOwner("BackupLimitTarget");
        var doc = json.createObjectNode().put("format", "webstation-workspace").put("formatVersion", 1).put("columns", 24);
        var cards = doc.putArray("cards");
        var layout = doc.putArray("layout");
        String prefix = "https://example.test/";
        var sample = new CardService.Card("00000000-0000-0000-0000-000000000000", "link", 1, "样本-0000", "light", false,
                json.createObjectNode().put("wanUrl", prefix), null);
        int overhead = json.writeValueAsBytes(sample).length;
        int limit = 2 * 1024 * 1024;
        for (int index = 0; index < 1000; index++) {
            String ref = "card-" + index;
            int budget = limit / 1000 + (index < limit % 1000 ? 1 : 0);
            cards.addObject().put("ref", ref).put("type", "link").put("configVersion", 1)
                    .put("title", String.format(Locale.ROOT, "样本-%04d", index)).put("style", "light")
                    .putObject("config").put("wanUrl", prefix + "a".repeat(budget - overhead));
            layout.addObject().put("cardRef", ref).put("w", 6).put("h", 1).put("x", index % 4 * 6).put("y", index / 4);
        }
        String first = previewBackupOk(source, json.writeValueAsBytes(doc)).path("id").stringValue();
        assertThat(successData(commitBackup(source, first, true)).path("cardCount").asInt()).isEqualTo(1000);
        var bytes = downloadBackup(source);
        String second = previewBackupOk(target, bytes).path("id").stringValue();
        assertThat(successData(commitBackup(target, second, true)).path("placedCount").asInt()).isEqualTo(1000);
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("SELECT SUM(data_bytes) FROM card_instances WHERE workspace_id=?", Long.class,
                target.account().workspaceId())).isEqualTo((long) limit);
    }

    private Map<String, Object> iconArchive(String title, String data) {
        return Map.of("format", "webstation-workspace", "formatVersion", 1, "columns", 24,
                "cards", List.of(Map.of("ref", "card", "type", "link", "configVersion", 1, "title", title, "style", "light",
                        "config", Map.of("wanUrl", "https://example.test/"), "iconRef", "icon")),
                "layout", List.of(Map.of("cardRef", "card", "x", 0, "y", 0, "w", 6, "h", 1)),
                "assets", List.of(Map.of("ref", "icon", "contentType", "image/png", "data", data)));
    }

    private byte[] downloadBackup(CardOwner owner) throws Exception {
        var request = HttpRequest.newBuilder(uri("/api/me/exports/workspace")).header("Cookie", owner.cookie())
                .header("Accept", "application/json").timeout(Duration.ofSeconds(25)).GET().build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(response.headers().firstValue("Content-Disposition").orElseThrow()).contains("attachment", "webstation-workspace.json");
        assertThat(response.headers().firstValue("X-WebStation-Backup-Owner")).contains(owner.account().username());
        return response.body();
    }

    private HttpResponse<String> previewBackup(CardOwner owner, String body) throws Exception {
        return previewBackup(owner, body.getBytes(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> previewBackup(CardOwner owner, byte[] bytes) throws Exception {
        var request = HttpRequest.newBuilder(uri("/api/me/imports/preview")).header("Cookie", owner.cookie())
                .header("X-CSRF-TOKEN", owner.token()).header("Content-Type", "application/octet-stream")
                .timeout(Duration.ofSeconds(25)).POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode previewBackupOk(CardOwner owner, byte[] bytes) throws Exception {
        var result = previewBackup(owner, bytes);
        assertThat(result.statusCode()).as(result.body()).isEqualTo(201);
        return successData(result);
    }

    private HttpResponse<String> commitBackup(CardOwner owner, String id, boolean confirm) throws Exception {
        var request = HttpRequest.newBuilder(uri("/api/me/imports/" + id + "/commit")).header("Cookie", owner.cookie())
                .header("X-CSRF-TOKEN", owner.token()).header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(25)).POST(HttpRequest.BodyPublishers.ofString("{\"confirm\":" + confirm + '}')).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static Path backupStage(String id) { return STORAGE.resolve("imports").resolve(id + ".json"); }

    private CardOwner layoutOwner(String username) throws Exception {
        var account = createMember(username, "ACTIVE", "a disposable test password");
        var identity = identities.findActiveIdentity(account.id(), 0);
        assertThat(identity).isNotNull();
        // HTTP 测试仍通过真实 Cookie、CSRF 和代数校验；已有登录测试继续覆盖限流本身。
        var csrf = AuthenticatedSessionFixture.authenticated(sessions, identity);
        return new CardOwner(account, csrf.cookie(), csrf.token());
    }

    private JsonNode layout(CardOwner owner) throws Exception {
        var response = api("GET", "/api/me/layout", owner.cookie(), null, null);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        return successData(response);
    }

    private JsonNode home(CardOwner owner) throws Exception {
        return successData(api("GET", "/api/home", owner.cookie(), null, null));
    }

    private boolean placed(CardOwner owner, String id) throws Exception {
        var items = successData(api("GET", "/api/me/cards", owner.cookie(), null, null)).path("items");
        for (var row : items) if (id.equals(cardId(row))) return row.path("placed").asBoolean();
        throw new AssertionError("Missing card summary");
    }

    private HttpResponse<String> putLayout(CardOwner owner, long revision, List<?> items, List<?> newCards, List<?> updates) throws Exception {
        return api("PUT", "/api/me/layout", owner.cookie(), owner.token(), json.writeValueAsString(
                Map.of("baseRevision", revision, "items", items, "newCards", newCards, "cardUpdates", updates)));
    }

    private static String cardId(JsonNode row) { return row.path("id").stringValue(); }

    private static Map<String, Object> position(String id, int x, int y, int w, int h) {
        return Map.of("cardId", id, "x", x, "y", y, "w", w, "h", h);
    }

    private static Map<String, Object> temporaryPosition(String id, int x, int y, int w, int h) {
        return Map.of("clientId", id, "x", x, "y", y, "w", w, "h", h);
    }

    private static Map<String, Object> newLink(String id, String title) {
        return Map.of("clientId", id, "type", "link", "title", title, "style", "dark", "config", Map.of("wanUrl", "https://new.test/"));
    }

    @Test
    void packagesMapperMigrationAndVueAssetsTogether() throws IOException {
        try (var jar = new ZipFile("target/webstation.jar")) {
            assertThat(jar.getEntry("BOOT-INF/classes/wenrun/webStation/WebStationApplication.class")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/io/github/wenrun/webstation/WebStationApplication.class")).isNull();
            assertThat(jar.getEntry("BOOT-INF/classes/application-dev.yml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/application-prod.yml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/mapper/SiteMapper.xml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/mapper/CardMapper.xml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/mapper/LayoutMapper.xml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/mapper/PublicNavigationMapper.xml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V1__platform_baseline.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V2__standardize_table_definitions.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V3__add_user_profiles.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V4__add_admin_audit.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V5__add_card_instances.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V6__add_layout_items.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V7__add_protected_media.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V8__add_appearance_settings.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V9__add_plugin_catalog.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V10__add_workspace_import_jobs.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V11__remove_lan_origins.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V12__add_clock_plugin_catalog.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V13__add_search_plugin_catalog.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V15__add_media_storage.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V16__guest_workspace.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V17__add_weather_plugin_catalog.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V19__split_card_templates.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V18__add_qweather_settings.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V15__guest_workspace.sql")).isNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V14__add_card_appearance.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/mapper/MediaAssetMapper.xml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/static/index.html")).isNotNull();
        }
    }

    private HttpResponse<String> register(String username, String password, CsrfFixture token) throws Exception {
        return api("POST", "/api/auth/register", token.cookie(), token.token(),
                json.writeValueAsString(Map.of("username", username, "password", password, "confirmPassword", password)));
    }

    private String passwordChange(String currentPassword, String newPassword) {
        return json.writeValueAsString(Map.of("currentPassword", currentPassword, "newPassword", newPassword, "confirmPassword", newPassword));
    }

    private static <S extends Session> String createSessionWithAttribute(SessionRepository<S> repository, String value) {
        S session = repository.createSession();
        session.setAttribute("fixture", value);
        repository.save(session);
        return session.getId();
    }

    private void verifyAdministratorWebSession(UserRow admin, String password) throws Exception {
        var before = csrf(null);
        var login = api("POST", "/api/auth/login", before.cookie(), before.token(),
                credentials("  " + admin.getUsername().toUpperCase(Locale.ROOT) + "  ", password));
        assertThat(login.statusCode()).isEqualTo(204);
        assertThat(login.body()).isEmpty();
        String active = sessionCookie(login);
        assertThat(active).isNotNull().isNotEqualTo(before.cookie());
        assertThat(login.headers().firstValue("Set-Cookie").orElseThrow()).contains("HttpOnly", "SameSite=Lax");
        assertThat(login.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(api("GET", "/api/me/session", before.cookie(), null, null).statusCode()).isEqualTo(401);
        assertThat(viewer(active)).isEqualTo(admin.getUsername());
        var personal = api("GET", "/api/home", active, null, null);
        var personalData = successData(personal);
        assertThat(personalData.path("view").stringValue()).isEqualTo("personal");
        assertThat(personalData.path("viewer").path("username").stringValue()).isEqualTo(admin.getUsername());
        var publicView = api("GET", "/api/home?view=public", active, null, null);
        assertThat(publicView.body()).contains("\"view\":\"public\"").doesNotContain("\"viewer\"", admin.getUsername());
        assertThat(api("GET", "/api/admin/users", active, null, null).statusCode()).isEqualTo(200);

        assertThat(api("POST", "/api/auth/logout", active, before.token(), null).statusCode()).isEqualTo(403);
        var after = csrf(active);
        var wrongMethod = api("DELETE", "/api/me/profile", after.cookie(), after.token(), null);
        assertError(wrongMethod, 405, "METHOD_NOT_ALLOWED");
        assertThat(wrongMethod.headers().firstValue("Allow").orElseThrow()).contains("GET", "PATCH");
        assertThat(api("POST", "/api/auth/logout", active, before.token(), null).statusCode()).isEqualTo(403);
        var logout = api("POST", "/api/auth/logout", after.cookie(), after.token(), null);
        assertThat(logout.statusCode()).isEqualTo(204);
        assertThat(logout.body()).isEmpty();
        assertThat(logout.headers().firstValue("Set-Cookie").orElseThrow()).contains("Max-Age=0");
        assertThat(api("GET", "/api/me/session", after.cookie(), null, null).statusCode()).isEqualTo(401);
        assertThat(api("GET", "/api/home", after.cookie(), null, null).body()).contains("\"view\":\"public\"");
    }

    private void verifySiteManagement(UserRow adminUser, String password) throws Exception {
        String adminCookie = loggedInCookie(adminUser.getUsername(), password);
        var token = csrf(adminCookie);
        var info = successData(api("GET", "/api/me/session", adminCookie, null, null));
        assertThat(info.path("canManageSite").asBoolean()).isTrue();
        var member = createMember("Managed_Fixture", "ACTIVE", password);
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO user_profiles (id, user_id, email, phone) VALUES (?, ?, ?, ?)",
                UUID.randomUUID().toString(), member.id(), "private-managed@example.test", "+86 139-0013-8000");
        var listing = api("GET", "/api/admin/users?q=MANAGED_&size=1", adminCookie, null, null);
        assertThat(listing.statusCode()).isEqualTo(200);
        assertThat(listing.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(listing.body()).contains(member.username(), "MEMBER", "ACTIVE", "createdAt")
                .doesNotContain("private-managed@example.test", "139-0013", "password", "workspace", "avatar", "sessionEpoch");
        // 列表受搜索和分页限制，由服务端指出唯一启用中的管理员；这里只有 adminUser 一个，id 与其一致。
        assertThat(successData(listing).path("lastActiveAdminId").asText()).isEqualTo(adminUser.getId());
        assertThat(api("GET", "/api/admin/users?size=1", adminCookie, null, null).body()).contains("\"hasMore\":true");
        assertThat(api("GET", "/api/admin/users?page=0", adminCookie, null, null).statusCode()).isEqualTo(400);
        assertError(api("GET", "/api/admin/users?page=not-a-number", adminCookie, null, null), 400, "INVALID_REQUEST");

        try {
            var settings = api("PATCH", "/api/admin/site", adminCookie, token.token(),
                    json.writeValueAsString(Map.of("registrationOpen", false)));
            assertThat(settings.statusCode()).isEqualTo(200);
            assertThat(settings.body()).contains("\"registrationOpen\":false").doesNotContain("lanOrigins");
            assertThat(get("/api/site/public").body()).contains("\"registrationAvailable\":false");
            // 站点配置只接受注册开关；旧客户端多提交的内网入口字段让整个请求被拒，开关保持不变。
            var rejectedSettings = api("PATCH", "/api/admin/site", adminCookie, token.token(),
                    "{\"registrationOpen\":true,\"lanOrigins\":[\"http://bad-origin.example.test/forbidden-path\"]}");
            assertThat(rejectedSettings.statusCode()).isEqualTo(400);
            assertThat(rejectedSettings.body()).contains("INVALID_REQUEST").doesNotContain("forbidden-path");
            assertThat(get("/api/site/public").body()).contains("\"registrationAvailable\":false");
            assertThat(register("ManagementClosedSignup", password, csrf(null)).statusCode()).isEqualTo(403);

            String old = loggedInCookie(member.username(), password);
            assertThat(successData(api("GET", "/api/home", old, null, null)).path("network"))
                    .isEqualTo(json.valueToTree(Map.of("mode", "auto", "clientNetwork", "unknown")));
            assertThat(userStatus(adminCookie, token.token(), member.id(), "DISABLED").statusCode()).isEqualTo(204);
            assertThat(api("GET", "/api/me/session", old, null, null).statusCode()).isEqualTo(401);
            var disabled = csrf(null);
            assertThat(api("POST", "/api/auth/login", disabled.cookie(), disabled.token(), credentials(member.username(), password)).statusCode())
                    .isEqualTo(401);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspaces WHERE owner_user_id = ?", Long.class, member.id())).isEqualTo(1);
            assertThat(userStatus(adminCookie, token.token(), member.id(), "ACTIVE").statusCode()).isEqualTo(204);
            assertThat(api("GET", "/api/me/session", old, null, null).statusCode()).isEqualTo(401);
            String newer = loggedInCookie(member.username(), password);
            assertThat(api("POST", "/api/admin/users/" + member.id() + "/revoke-sessions", adminCookie, token.token(), null).statusCode())
                    .isEqualTo(204);
            assertThat(api("GET", "/api/me/session", newer, null, null).statusCode()).isEqualTo(401);
            assertThat(viewer(loggedInCookie(member.username(), password))).isEqualTo(member.username());

            var lastAdmin = userStatus(adminCookie, token.token(), adminUser.getId(), "DISABLED");
            assertThat(lastAdmin.statusCode()).isEqualTo(409);
            assertThat(lastAdmin.body()).contains("LAST_ACTIVE_ADMIN");
            assertThat(viewer(adminCookie)).isEqualTo(adminUser.getUsername());
            var audit = api("GET", "/api/admin/audit?size=100", adminCookie, null, null);
            assertThat(audit.statusCode()).isEqualTo(200);
            assertThat(audit.body()).contains(adminUser.getUsername(), "REGISTRATION_UPDATE",
                    "ACCOUNT_STATUS_UPDATE", "SESSIONS_REVOKE", "SUCCESS", "FAILED", "LAST_ACTIVE_ADMIN",
                    lastAdmin.headers().firstValue("X-Request-Id").orElseThrow())
                    .doesNotContain("private-managed@example.test", "139-0013", "password", "LAN_ORIGINS_UPDATE");
            assertThat(api("GET", "/api/admin/audit?size=1", adminCookie, null, null).body()).contains("\"hasMore\":true");
        } finally {
            // 还原隔离测试库中的开关，避免干扰其他注册用例。
            jdbc.update("UPDATE site_settings SET registration_open = TRUE WHERE id = 1");
        }

        verifyParallelAdministratorProtection(adminUser, adminCookie, token.token(), password);
    }

    private void verifyParallelAdministratorProtection(UserRow first, String firstCookie, String firstToken, String password) throws Exception {
        var second = createMember("SecondAdminProbe", "ACTIVE", password);
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", second.id());
        try {
            // 两个启用中的管理员时，列表不再指向任何一行，两行都显示操作按钮。
            assertThat(successData(api("GET", "/api/admin/users", firstCookie, null, null)).path("lastActiveAdminId").isNull()).isTrue();
            String secondCookie = loggedInCookie(second.username(), password);
            String secondToken = csrf(secondCookie).token();
            var start = new CountDownLatch(1);
            try (var executor = Executors.newFixedThreadPool(2)) {
                var a = executor.submit(() -> { start.await(); return userStatus(firstCookie, firstToken, second.id(), "DISABLED").statusCode(); });
                var b = executor.submit(() -> { start.await(); return userStatus(secondCookie, secondToken, first.getId(), "DISABLED").statusCode(); });
                start.countDown();
                var statuses = java.util.List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
                assertThat(statuses.stream().filter(code -> code == 204).count()).isEqualTo(1);
                assertThat(statuses).allMatch(code -> code == 204 || code == 401 || code == 403 || code == 409);
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role='ADMIN' AND status='ACTIVE'", Long.class)).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE users SET status = 'ACTIVE' WHERE id = ?", first.getId());
            jdbc.update("DELETE FROM workspaces WHERE owner_user_id = ?", second.id());
            jdbc.update("DELETE FROM users WHERE id = ?", second.id());
        }
    }

    private HttpResponse<String> userStatus(String cookie, String token, String userId, String status) throws Exception {
        return api("PUT", "/api/admin/users/" + userId + "/status", cookie, token, json.writeValueAsString(Map.of("status", status)));
    }

    private AccountFixture createMember(String username, String status, String password) {
        String userId = UUID.randomUUID().toString();
        String workspaceId = UUID.randomUUID().toString();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("""
                INSERT INTO users (id, username, username_key, password_hash, role, status)
                VALUES (?, ?, ?, ?, 'MEMBER', ?)
                """, userId, username, username.toLowerCase(Locale.ROOT), AccountCredentials.passwordEncoder().encode(password), status);
        jdbc.update("INSERT INTO workspaces (id, owner_user_id) VALUES (?, ?)", workspaceId, userId);
        return new AccountFixture(userId, workspaceId, username);
    }

    private String loggedInCookie(String username, String password) throws Exception {
        var before = csrf(null);
        var response = api("POST", "/api/auth/login", before.cookie(), before.token(), credentials(username, password));
        assertThat(response.statusCode()).isEqualTo(204);
        String authenticated = sessionCookie(response);
        assertThat(authenticated).isNotNull().isNotEqualTo(before.cookie());
        return authenticated;
    }

    private String viewer(String cookie) throws Exception {
        var response = api("GET", "/api/me/session", cookie, null, null);
        assertThat(response.statusCode()).isEqualTo(200);
        var body = successData(response);
        assertThat(body.path("siteName").isString()).isTrue();
        assertThat(body.path("canManageSite").isBoolean()).isTrue();
        return body.get("username").stringValue();
    }

    private CsrfFixture csrf(String cookie) throws Exception {
        var response = api("GET", "/api/auth/csrf", cookie, null, null);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        String returned = sessionCookie(response);
        assertThat(returned != null || cookie != null).isTrue();
        String token = successData(response).path("token").stringValue();
        assertThat(token).isNotBlank();
        return new CsrfFixture(returned == null ? cookie : returned, token);
    }

    private JsonNode successData(HttpResponse<String> response) {
        assertThat(response.statusCode()).isBetween(200, 299);
        return envelope(response, "OK");
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(envelope(response, code).isNull()).isTrue();
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
    }

    private JsonNode envelope(HttpResponse<String> response, String code) {
        var body = json.readTree(response.body());
        assertThat(body.path("code").stringValue()).isEqualTo(code);
        assertThat(body.path("message").stringValue()).isNotBlank();
        assertThat(body.path("requestId").stringValue()).isEqualTo(response.headers().firstValue("X-Request-Id").orElseThrow());
        assertThat(body.path("fieldErrors").isArray()).isTrue();
        assertThat(body.has("data")).isTrue();
        return body.get("data");
    }

    private String credentials(String username, String password) {
        return json.writeValueAsString(Map.of("username", username, "password", password));
    }

    private static String sessionCookie(HttpResponse<?> response) {
        return response.headers().allValues("Set-Cookie").stream().filter(value -> value.startsWith("SESSION="))
                .map(value -> value.split(";", 2)[0]).findFirst().orElse(null);
    }

    private HttpResponse<String> api(String method, String path, String cookie, String token, String body) throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(8));
        if (cookie != null) request.header("Cookie", cookie);
        if (token != null) request.header("X-CSRF-TOKEN", token);
        if (body != null) request.header("Content-Type", "application/json");
        return client.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private record AccountFixture(String id, String workspaceId, String username) {}
    private record CsrfFixture(String cookie, String token) {}

    private static <S extends Session> void saveAttributeAfterDeletingSession(SessionRepository<S> repository, String id) {
        S stale = repository.findById(id);
        assertThat(stale).isNotNull();
        repository.deleteById(id);
        stale.setAttribute("late-attribute", "must not become orphaned");
        repository.save(stale);
    }

    private boolean initializeAfter(CountDownLatch start, String username, String hash) throws InterruptedException {
        start.await();
        try {
            firstAdmin.initialize(AccountCredentials.normalizeUsername(username), hash);
            return true;
        } catch (FirstAdminInitializer.InitializationRejected expected) {
            return false;
        }
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return client.send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static Path temporaryStorage() {
        try {
            return Files.createTempDirectory("webstation-it-storage-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少集成测试配置：" + name);
        }
        return value;
    }
}
