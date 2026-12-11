package wenrun.webStation.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

class DatabaseProfilesTest {
    @TempDir Path configDirectory;

    @Test
    void defaultsToTheLocalDevelopmentDatabase() {
        try (var context = loadConfig(new MockEnvironment())) {
            context.refresh();
            var env = context.getEnvironment();
            assertThat(env.getDefaultProfiles()).containsExactly("dev");
            assertThat(env.getProperty("spring.datasource.url")).isEqualTo("jdbc:mysql://127.0.0.1:3306/webstation_dev");
            assertThat(env.getProperty("spring.datasource.password")).isEmpty();
            assertThat(env.getProperty("webstation.storage.root")).isEqualTo("./data");
        }
    }

    @Test
    void readsLocalDevelopmentOverridesFromAnExternalFile() throws IOException {
        Path file = configDirectory.resolve("application-dev.local.yml");
        Files.writeString(file, """
                spring:
                  datasource:
                    url: jdbc:mysql://127.0.0.1:3307/webstation_local_test
                    username: local_test
                    password: local-test-placeholder-only
                """);
        var env = new MockEnvironment().withProperty("WEBSTATION_DEV_CONFIG_FILE", file.toString());
        try (var context = loadConfig(env)) {
            context.refresh();
            assertThat(env.getProperty("spring.datasource.url")).isEqualTo("jdbc:mysql://127.0.0.1:3307/webstation_local_test");
            assertThat(env.getProperty("spring.datasource.username")).isEqualTo("local_test");
            assertThat(env.getProperty("spring.datasource.password")).isEqualTo("local-test-placeholder-only");
            assertThat(env.getProperty("webstation.storage.root")).isEqualTo("./data");
        }
    }

    @Test
    void loadsProductionValuesWithoutFallingBackToDevelopment() {
        var env = productionEnvironment().withProperty("SPRING_DATASOURCE_PASSWORD", "test-placeholder-only");
        try (var context = loadConfig(env)) {
            context.refresh();
            assertThat(env.getActiveProfiles()).containsExactly("prod");
            assertThat(env.getProperty("spring.datasource.url")).isEqualTo("jdbc:mysql://mysql.internal.example:3306/webstation");
            assertThat(env.getProperty("spring.datasource.username")).isEqualTo("webstation_app");
            assertThat(env.getProperty("spring.datasource.password")).isEqualTo("test-placeholder-only");
            assertThat(env.getProperty("webstation.storage.root")).isEqualTo("/data");
        }
    }

    @Test
    void rejectsMissingProductionPasswordBeforeStarting() {
        try (var context = loadConfig(productionEnvironment())) {
            assertThatThrownBy(context::refresh)
                    .hasMessageContaining("prod 环境必须配置 spring.datasource.password")
                    .hasMessageNotContaining("mysql.internal.example");
        }
    }

    private static MockEnvironment productionEnvironment() {
        return new MockEnvironment().withProperty("spring.profiles.active", "prod")
                .withProperty("SPRING_DATASOURCE_URL", "jdbc:mysql://mysql.internal.example:3306/webstation")
                .withProperty("SPRING_DATASOURCE_USERNAME", "webstation_app");
    }

    private AnnotationConfigApplicationContext loadConfig(MockEnvironment env) {
        // 隔离开发者的本机配置，只验证配置加载，不创建连接池或访问数据库。
        if (!env.containsProperty("WEBSTATION_DEV_CONFIG_FILE")) {
            env.setProperty("WEBSTATION_DEV_CONFIG_FILE", configDirectory.resolve("not-present.yml").toString());
        }
        var context = new AnnotationConfigApplicationContext();
        context.setEnvironment(env);
        new ConfigDataApplicationContextInitializer().initialize(context);
        context.register(ProductionDatabaseConfiguration.class);
        return context;
    }
}
