package wenrun.webStation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.http.RequestFailure;

class CardAppearanceTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void keepsOnlyKnownOverridesAndDropsDefaultValues() {
        // 缺省输入与空对象都表示完全跟随平台样式。
        assertThat(CardAppearance.normalize(null)).isNull();
        assertThat(CardAppearance.normalize(json.readTree("null"))).isNull();
        assertThat(CardAppearance.normalize(json.readTree("{}"))).isEqualTo(json.createObjectNode());
        assertThat(CardAppearance.normalize(json.readTree(
                "{\"opacity\":1,\"fontScale\":\"standard\",\"padding\":\"standard\"}")))
                .isEqualTo(json.createObjectNode());
        assertThat(CardAppearance.normalize(json.readTree(
                "{\"opacity\":0.8,\"fontScale\":\"small\",\"padding\":\"compact\",\"background\":\"#AABBCC\"}")))
                .isEqualTo(json.readTree("{\"opacity\":0.8,\"fontScale\":\"small\",\"padding\":\"compact\",\"background\":\"#aabbcc\"}"));
    }

    @Test
    void normalizesBorderAndDropsEmptyBorderObject() {
        assertThat(CardAppearance.normalize(json.readTree(
                "{\"border\":{\"color\":\"#112233\",\"width\":2,\"radius\":9}}")))
                .isEqualTo(json.readTree("{\"border\":{\"color\":\"#112233\",\"width\":2,\"radius\":9}}"));
        // 宽度 0（无边框）与圆角 0 是有效覆盖，不按默认值剔除。
        assertThat(CardAppearance.normalize(json.readTree("{\"border\":{\"width\":0,\"radius\":0}}")))
                .isEqualTo(json.readTree("{\"border\":{\"width\":0,\"radius\":0}}"));
        assertThat(CardAppearance.normalize(json.readTree("{\"border\":{}}"))).isEqualTo(json.createObjectNode());
    }

    @Test
    void normalizesBackgroundOpacityIndependently() {
        assertThat(CardAppearance.normalize(json.readTree("{\"opacity\":0.8,\"backgroundOpacity\":0}")))
                .isEqualTo(json.readTree("{\"opacity\":0.8,\"backgroundOpacity\":0.0}"));
        assertThat(CardAppearance.normalize(json.readTree("{\"backgroundOpacity\":1}")))
                .isEqualTo(json.createObjectNode());
    }

    @Test
    void normalizesNumericScaleAndPadding() {
        assertThat(CardAppearance.normalize(json.readTree("{\"contentScale\":100,\"paddingX\":0,\"paddingY\":16}")))
                .isEqualTo(json.readTree("{\"paddingX\":0,\"paddingY\":16}"));
        assertThat(CardAppearance.normalize(json.readTree("{\"contentScale\":125}")))
                .isEqualTo(json.readTree("{\"contentScale\":125}"));
    }

    @Test
    void rejectsUnknownFieldsAndOutOfRangeValues() {
        for (String bad : List.of("[]", "42", "{\"opaque\":0.8}", "{\"opacity\":\"0.8\"}", "{\"opacity\":0.29}",
                "{\"opacity\":1.01}", "{\"fontScale\":\"huge\"}", "{\"padding\":\"tight\"}",
                "{\"background\":\"aabbcc\"}", "{\"background\":\"#aabb\"}", "{\"background\":16777215}",
                "{\"border\":{\"color\":\"#11223\"}}", "{\"border\":{\"width\":7}}", "{\"border\":{\"width\":-1}}",
                "{\"border\":{\"radius\":29}}", "{\"border\":{\"width\":1.5}}", "{\"border\":{\"shadow\":\"up\"}}",
                "{\"fontScale\":null}", "{\"backgroundOpacity\":-0.1}", "{\"backgroundOpacity\":1.1}", "{\"backgroundOpacity\":null}",
                "{\"contentScale\":151}", "{\"contentScale\":50.5}", "{\"paddingX\":-1}", "{\"paddingY\":65}")) {
            assertThatThrownBy(() -> CardAppearance.normalize(json.readTree(bad))).isInstanceOfSatisfying(
                    RequestFailure.class, failure -> {
                        assertThat(failure.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                        assertThat(failure.code()).isEqualTo("INVALID_CARD_APPEARANCE");
                    });
        }
    }
}
