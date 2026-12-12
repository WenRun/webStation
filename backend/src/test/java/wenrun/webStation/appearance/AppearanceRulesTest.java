package wenrun.webStation.appearance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static wenrun.webStation.appearance.AppearanceModels.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import wenrun.webStation.http.RequestFailure;

class AppearanceRulesTest {
    static final String IMAGE = "c0a8689c-a1a1-4000-8000-123456789abc";

    @Test
    void resolvesEachBrandItemAndEachFilingWithoutMixingNumberAndUrl() {
        var base = AppearanceRules.normalize(new Config(" Brand ", IMAGE, new Filing("D-1", "https://example.test/a"),
                new Filing("D-2", null), null, "rotation", 5, null, List.of(IMAGE)), true);
        var personal = AppearanceRules.normalize(new Config(" 个人 ", null, new Filing("P-1", " "), null,
                new Visibility(null, false, null), "fixed", 15, null, List.of()), false);
        var resolved = AppearanceRules.resolve(base, personal);
        assertThat(resolved.name()).isEqualTo("个人");
        assertThat(resolved.logoUrl()).isEqualTo("/api/public/assets/" + IMAGE);
        assertThat(resolved.filings()).containsExactly(new Filing("P-1", null), new Filing("D-2", null));
        assertThat(resolved.visibility()).isEqualTo(new Visibility(true, false, true));
        assertThat(resolved.background().mode()).isEqualTo("rotation");
        assertThat(resolved.background().intervalSeconds()).isEqualTo(5);
    }

    @Test
    void rejectsDuplicateImagesAndCredentialedLinksAndNormalizesMissingFixedImage() {
        var draft = new Config(null, null, null, null, null, "fixed", 15, "removed", List.of(IMAGE));
        assertThat(AppearanceRules.normalize(draft, true).fixedAssetId()).isEqualTo(IMAGE);
        assertThatThrownBy(() -> AppearanceRules.normalize(new Config(null, null, null, null,
                null, null, null, null, List.of(IMAGE, IMAGE)), false)).isInstanceOf(RequestFailure.class);
        assertThatThrownBy(() -> AppearanceRules.normalize(new Config(null, null, new Filing("ICP", "https://someone@example.test"),
                null, null, null, null, null, List.of()), true)).isInstanceOf(RequestFailure.class);
    }
}
