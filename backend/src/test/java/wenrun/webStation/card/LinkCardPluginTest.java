package wenrun.webStation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.http.RequestFailure;

class LinkCardPluginTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final LinkCardPlugin link = new LinkCardPlugin();

    @Test
    void registersStableDefinitionAndFailsOnDuplicateType() {
        var registry = new CardPluginRegistry(List.of(link));
        var definition = registry.definitions().getFirst();
        assertThat(registry.require("link")).isSameAs(link);
        assertThat(definition.type()).isEqualTo("link");
        assertThat(definition.releaseVersion()).isEqualTo("1.0.0");
        assertThat(definition.configVersion()).isOne();
        assertThat(definition.defaultSize()).isEqualTo(new CardDefinition.Size(6, 1));
        assertThat(definition.minSize()).isEqualTo(new CardDefinition.Size(4, 1));
        assertThat(definition.styles().stream().map(CardDefinition.Style::id)).containsExactly("light", "soft", "dark");
        assertThat(definition.defaultStyle()).isEqualTo("light");
        assertThatThrownBy(() -> new CardPluginRegistry(List.of(link, new LinkCardPlugin())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("link");
    }

    @Test
    void preservesPathQueryFragmentAndOmitsAnEmptyAddress() {
        var normalized = link.normalize(json.readTree("""
                {"lanUrl":" http://[::1]:8443/路径?name=a%20b&value=%25#内容 ","wanUrl":"   "}
                """));
        assertThat(normalized.path("lanUrl").stringValue()).isEqualTo("http://[::1]:8443/路径?name=a%20b&value=%25#内容");
        assertThat(normalized.has("wanUrl")).isFalse();
    }

    @Test
    void countsUrlLengthByUnicodeCodePoint() {
        String prefix = "https://example.test/";
        String limit = prefix + "😀".repeat(2048 - prefix.length());
        var config = json.createObjectNode().put("wanUrl", limit);
        assertThat(link.normalize(config).path("wanUrl").stringValue()).isEqualTo(limit);
        assertThatThrownBy(() -> link.normalize(config.put("wanUrl", limit + "😀")))
                .isInstanceOfSatisfying(RequestFailure.class, failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(failure.code()).isEqualTo("INVALID_CARD_URL");
                });
    }
}
