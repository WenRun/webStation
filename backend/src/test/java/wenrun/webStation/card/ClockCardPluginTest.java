package wenrun.webStation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.http.RequestFailure;

class ClockCardPluginTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final ClockCardPlugin clock = new ClockCardPlugin();

    @Test
    void registersStableDefinitionAndFailsOnDuplicateType() {
        var registry = new CardPluginRegistry(List.of(new LinkCardPlugin(), clock));
        assertThat(registry.require("clock")).isSameAs(clock);
        // definitions 按 type 排序，clock 排在 link 之前。
        var definition = registry.definitions().getFirst();
        assertThat(definition.type()).isEqualTo("clock");
        assertThat(definition.releaseVersion()).isEqualTo("1.0.0");
        assertThat(definition.configVersion()).isOne();
        assertThat(definition.name()).isEqualTo("时钟");
        assertThat(definition.defaultSize()).isEqualTo(new CardDefinition.Size(6, 4));
        assertThat(definition.minSize()).isEqualTo(new CardDefinition.Size(4, 1));
        assertThat(definition.styles().stream().map(CardDefinition.Style::id))
                .containsExactly("analog", "digital", "world", "flip", "calendar", "aurora", "clear", "rings", "nixie", "matrix");
        assertThat(definition.defaultStyle()).isEqualTo("digital");
        assertThatThrownBy(() -> new CardPluginRegistry(List.of(clock, new ClockCardPlugin())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("clock");
    }

    @Test
    void keepsOnlyKnownSettingsAndDeduplicatesCitiesInOrder() {
        assertThat(clock.normalize(json.readTree("{}"))).isEqualTo(json.createObjectNode());
        assertThat(clock.normalize(json.readTree(
                "{\"format\":\"12\",\"cities\":[\"tokyo\",\"tokyo\",\"london\",\"paris\"]}")))
                .isEqualTo(json.readTree("{\"format\":\"12\",\"cities\":[\"tokyo\",\"london\",\"paris\"]}"));
        // 缺省的键保持缺失；展示端自行补默认值，后端不替样式决定设置。
        assertThat(clock.normalize(json.readTree("{\"format\":\"24\"}")))
                .isEqualTo(json.readTree("{\"format\":\"24\"}"));
        assertThat(clock.normalize(json.readTree("{\"cities\":[\"sydney\"]}")))
                .isEqualTo(json.readTree("{\"cities\":[\"sydney\"]}"));
    }

    @Test
    void rejectsUnknownFieldsAndOutOfRangeSettings() {
        for (String bad : List.of("null", "[]", "{\"style\":\"dark\"}", "{\"format\":\"13\"}", "{\"format\":24}",
                "{\"format\":null}", "{\"cities\":[]}", "{\"cities\":\"tokyo\"}", "{\"cities\":[\"tokyo\",42]}",
                "{\"cities\":[\"berlin\"]}", "{\"cities\":[\"tokyo\",\"london\",\"paris\",\"dubai\"]}",
                "{\"format\":\"12\",\"cities\":[],\"extra\":1}")) {
            assertThatThrownBy(() -> clock.normalize(json.readTree(bad))).isInstanceOfSatisfying(
                    RequestFailure.class, failure -> {
                        assertThat(failure.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                        assertThat(failure.code()).isEqualTo("INVALID_CARD_CONFIG");
                    });
        }
    }

    @Test
    void projectsWhitelistedVisitorFieldsAndSurvivesCorruptConfig() {
        var input = json.readTree("{\"format\":\"12\",\"cities\":[\"london\"],\"extra\":\"私有内容\"}");
        assertThat(clock.publicFields(input)).isEqualTo(json.readTree("{\"format\":\"12\",\"cities\":[\"london\"]}"));
        assertThat(input.has("extra")).isTrue();
        // 单个键损坏只丢弃该键；两个键都不可用时保持空投影。
        assertThat(clock.publicFields(json.readTree("{\"format\":\"25\",\"cities\":[\"london\"]}")))
                .isEqualTo(json.readTree("{\"cities\":[\"london\"]}"));
        assertThat(clock.publicFields(json.readTree("{\"format\":\"12\",\"cities\":[\"london\",\"nope\"]}")))
                .isEqualTo(json.readTree("{\"format\":\"12\",\"cities\":[\"london\"]}"));
        for (String corrupt : List.of("null", "[]", "{\"format\":\"25\"}", "{\"cities\":[\"nope\"]}",
                "{\"format\":true}", "{\"cities\":[\"tokyo\",\"london\",\"paris\",\"dubai\"]}")) {
            assertThat(clock.publicFields(json.readTree(corrupt))).isEqualTo(json.createObjectNode());
        }
    }
}
