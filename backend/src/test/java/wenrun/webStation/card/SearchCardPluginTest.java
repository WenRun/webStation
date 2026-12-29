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

    @Test
    void keepsOnlyKnownSettingsAndPreservesAbsentEngine() {
        assertThat(search.normalize(json.readTree("{}"))).isEqualTo(json.createObjectNode());
        assertThat(search.normalize(json.readTree("{\"engine\":\"baidu\"}")))
                .isEqualTo(json.readTree("{\"engine\":\"baidu\"}"));
        // 缺省的键保持缺失；展示端自行补默认引擎，后端不替卡片决定设置。
        assertThat(search.normalize(json.readTree("{\"engine\":\"duck\"}")))
                .isEqualTo(json.readTree("{\"engine\":\"duck\"}"));
    }

    @Test
    void rejectsUnknownFieldsAndUnknownEngines() {
        for (String bad : List.of("null", "[]", "{\"style\":\"dark\"}", "{\"engine\":\"360\"}",
                "{\"engine\":\"\"}", "{\"engine\":42}", "{\"engine\":null}", "{\"engine\":\"google\",\"extra\":1}",
                "{\"engine\":\"google\",\"format\":\"24\"}")) {
            assertThatThrownBy(() -> search.normalize(json.readTree(bad))).isInstanceOfSatisfying(
                    RequestFailure.class, failure -> {
                        assertThat(failure.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                        assertThat(failure.code()).isEqualTo("INVALID_CARD_CONFIG");
                    });
        }
    }

    @Test
    void projectsWhitelistedVisitorFieldsAndSurvivesCorruptConfig() {
        var input = json.readTree("{\"engine\":\"bing\",\"extra\":\"私有内容\"}");
        assertThat(search.publicFields(input)).isEqualTo(json.readTree("{\"engine\":\"bing\"}"));
        assertThat(input.has("extra")).isTrue();
        // 引擎损坏时省略该键，前端按默认引擎兜底。
        assertThat(search.publicFields(json.readTree("{\"engine\":\"360\"}")))
                .isEqualTo(json.createObjectNode());
        for (String corrupt : List.of("null", "[]", "{\"engine\":true}", "{\"engine\":\"\"}")) {
            assertThat(search.publicFields(json.readTree(corrupt))).isEqualTo(json.createObjectNode());
        }
    }
}
