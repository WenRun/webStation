package wenrun.webStation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.http.RequestFailure;

class WeatherCardPluginTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final WeatherCardPlugin plugin = new WeatherCardPlugin();

    @Test
    void validatesAndProjectsOnlyDisplayFields() {
        var config = json.readTree("""
                {"city":" 上海 ","unit":"C","latitude":31.2,"longitude":121.5}
                """);
        var normalized = plugin.normalize(config);
        assertThat(normalized.path("city").stringValue()).isEqualTo("上海");
        assertThat(plugin.publicFields(normalized)).isEqualTo(json.readTree("""
                {"city":"上海","unit":"C"}
                """));
        assertThat(plugin.definition().styles()).hasSize(8);
        var unresolved = json.readTree("{\"city\":\"上海\",\"unit\":\"C\"}");
        assertThat(plugin.normalize(unresolved)).isEqualTo(unresolved);
    }

    @Test
    void rejectsInvalidOrUnexpectedFields() {
        for (String input : new String[] {"{}", """
                {"city":"上海","unit":"K","latitude":31,"longitude":121}
                """, """
                {"city":"上海","unit":"C","latitude":91,"longitude":121}
                """, """
                {"city":"上海","unit":"C","latitude":31,"longitude":181}
                """, """
                {"city":"上海","unit":"C","latitude":31,"longitude":121,"url":"https://example.com"}
                """}) {
            assertThatThrownBy(() -> plugin.normalize(json.readTree(input))).isInstanceOf(RequestFailure.class);
        }
    }
}
