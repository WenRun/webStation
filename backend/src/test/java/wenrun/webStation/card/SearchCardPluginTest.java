package wenrun.webStation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.http.RequestFailure;

class SearchCardPluginTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final SearchCardPlugin search = new SearchCardPlugin();

    @Test
    void registersStableDefinitionAndFailsOnDuplicateType() {
        var registry = new CardPluginRegistry(List.of(new LinkCardPlugin(), new ClockCardPlugin(), search));
        assertThat(registry.require("search")).isSameAs(search);
        // definitions 按 type 排序，search 排在 clock、link 之后。
        var definition = registry.definitions().getLast();
        assertThat(definition.type()).isEqualTo("search");
        assertThat(definition.releaseVersion()).isEqualTo("1.0.0");
        assertThat(definition.configVersion()).isOne();
        assertThat(definition.name()).isEqualTo("搜索框");
        assertThat(definition.icon()).isEqualTo("search");
        assertThat(definition.defaultSize()).isEqualTo(new CardDefinition.Size(12, 2));
        assertThat(definition.minSize()).isEqualTo(new CardDefinition.Size(8, 1));
        assertThat(definition.styles()).hasSize(1);
        assertThat(definition.styles().getFirst().id()).isEqualTo("light");
        assertThat(definition.defaultStyle()).isEqualTo("light");
        assertThatThrownBy(() -> new CardPluginRegistry(List.of(search, new SearchCardPlugin())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("search");
    }

    private static final String CONFIG = """
            {"defaultEngine":1,"engines":[
              {"name":"Google","icon":"google","url":"https://www.google.com/search?q={query}"},
              {"name":"资料","icon":"auto","url":"https://example.org/find/{query}?lang=zh"}]}
            """;

    @Test
    void normalizesAndProjectsOnlyValidatedSettings() {
        var input = json.readTree(CONFIG.replace("auto", "rgba:" + "A".repeat(5462) + "=="));
        assertThat(search.normalize(input)).isEqualTo(input);
        assertThat(search.publicFields(input)).isEqualTo(input).isNotSameAs(input);
    }

    @Test
    void rejectsInvalidSelectionAndUnexpectedFields() {
        for (String bad : List.of("null", "[]", "{}", "{\"defaultEngine\":0,\"engines\":[]}",
                CONFIG.replace(":1", ":2"), CONFIG.replace(":1", ":-1"), CONFIG.replace(":1", ":0.5"),
                CONFIG.replace("Google", " "), CONFIG.replace("Google", "A".repeat(33)),
                CONFIG.replace("auto", "rgba:QQ=="), CONFIG.replace("auto", "https://example.org/icon"),
                CONFIG.replace("{\"name", "{\"secret\":true,\"name"), CONFIG.replace("{\"default", "{\"extra\":1,\"default"))) {
            assertInvalid(bad);
        }
        var many = json.readTree(CONFIG);
        var engines = (tools.jackson.databind.node.ArrayNode) many.path("engines");
        while (engines.size() < 9) engines.add(engines.get(0));
        assertInvalid(many.toString());
    }

    @Test
    void rejectsUnsafeOrAmbiguousTemplates() {
        for (String url : List.of("javascript:alert({query})", "//a.com/{query}", "https://u:p@a.com/{query}",
                "https://{query}.example.org/", "https://example.org:65536/{query}", "https://example.org/",
                "https://example.org/#{query}", "https://example.org/{query}?q={query}",
                "https://example.org/{query}?q=" + "a".repeat(2048))) {
            assertInvalid(CONFIG.replace("https://www.google.com/search?q={query}", url));
        }
    }

    private void assertInvalid(String input) {
        var node = json.readTree(input);
        assertThatThrownBy(() -> search.normalize(node)).isInstanceOfSatisfying(
                RequestFailure.class, failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(failure.code()).isEqualTo("INVALID_CARD_CONFIG");
                });
        assertThat(search.publicFields(node)).isEqualTo(json.createObjectNode());
    }
}
