package wenrun.webStation;

import static org.assertj.core.api.Assertions.assertThat;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import wenrun.webStation.account.AccountCredentials;
import wenrun.webStation.account.UserMapper;
import wenrun.webStation.account.UserRow;
import wenrun.webStation.bootstrap.DatabaseMigration;
import wenrun.webStation.bootstrap.FirstAdminInitializer;
import wenrun.webStation.workspace.WorkspaceMapper;
import wenrun.webStation.workspace.WorkspaceRow;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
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
    @Autowired FirstAdminInitializer firstAdmin;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcIndexedSessionRepository sessions;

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

        assertThat(DatabaseMigration.migrate(dataSource).migrationsExecuted).isEqualTo(1);
        assertThat(DatabaseMigration.migrate(dataSource).migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("SELECT username FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("LegacyMember");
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
        Files.deleteIfExists(STORAGE);
    }

    @Test
    void standardizesEveryManagedTableAndColumnWithoutForeignKeys() {
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'flyway_schema_history' AND TABLE_COMMENT <> ''
                """, Long.class)).isEqualTo(6L);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'flyway_schema_history' AND COLUMN_COMMENT = ''
                """, Long.class)).isZero();
        assertThat(jdbc.queryForList("""
                SELECT COLUMN_NAME FROM information_schema.KEY_COLUMN_USAGE
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'flyway_schema_history' AND CONSTRAINT_NAME = 'PRIMARY'
                """, String.class)).containsExactly("id", "id", "id", "id", "id", "id");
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
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"view\":\"public\"", "\"mode\":\"wan\"", "\"columns\":24", "\"cards\":[]")
                .doesNotContain("password", "username", "workspaceId", "lanOrigins");
        assertThat(response.headers().firstValue("cache-control")).contains("no-store");
        assertThat(response.headers().firstValue("set-cookie")).isEmpty();
        assertThat(get("/api/site/public").body()).contains("\"registrationAvailable\":false");
        assertThat(get("/api/home?workspaceId=not-public").statusCode()).isEqualTo(400);
    }

    @Test
    void servesOnlyKnownSpaRoutesAndFingerprintedResources() throws Exception {
        for (String path : new String[] { "/", "/help", "/privacy", "/login" }) {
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
        assertThat(get("/setup").statusCode()).isEqualTo(404);
        var post = HttpRequest.newBuilder(uri("/api/auth/register"))
                .POST(HttpRequest.BodyPublishers.noBody()).timeout(Duration.ofSeconds(5)).build();
        assertThat(client.send(post, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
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
                .isEqualTo(workspace.getId());
    }

    @Test
    void packagesMapperMigrationAndVueAssetsTogether() throws IOException {
        try (var jar = new ZipFile("target/webstation.jar")) {
            assertThat(jar.getEntry("BOOT-INF/classes/wenrun/webStation/WebStationApplication.class")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/io/github/wenrun/webstation/WebStationApplication.class")).isNull();
            assertThat(jar.getEntry("BOOT-INF/classes/application-dev.yml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/application-prod.yml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/mapper/SiteMapper.xml")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V1__platform_baseline.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/db/migration/V2__standardize_table_definitions.sql")).isNotNull();
            assertThat(jar.getEntry("BOOT-INF/classes/static/index.html")).isNotNull();
        }
    }

    private static <S extends Session> String createSessionWithAttribute(SessionRepository<S> repository, String value) {
        S session = repository.createSession();
        session.setAttribute("fixture", value);
        repository.save(session);
        return session.getId();
    }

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
