package wenrun.webStation.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import wenrun.webStation.http.RequestFailure;

class PluginCatalogServiceTest {
    private final PluginCatalogMapper mapper = mock(PluginCatalogMapper.class);
    private final PluginCatalogService catalog = new PluginCatalogService(new CardPluginRegistry(List.of(new LinkCardPlugin())), mapper);

    @Test
    void onlyExposesCompiledTypesAndFallsBackWhenOldOverridesNoLongerFit() {
        var saved = new PluginCatalogMapper.Row("link", true, "保留名称", null, "retired-style", 1, 2, 7, 10, false, null, null);
        var foreign = new PluginCatalogMapper.Row("not-compiled", true, "无代码", null, null, null, null, 0, 10, false, null, null);
        when(mapper.list()).thenReturn(List.of(foreign, saved));
        var entries = catalog.adminList();
        assertThat(entries).hasSize(1);
        assertThat(entries.getFirst().template().name()).isEqualTo("保留名称");
        assertThat(entries.getFirst().template().defaultStyle()).isEqualTo("light");
        assertThat(entries.getFirst().template().defaultSize()).isEqualTo(new CardDefinition.Size(6, 2));
        assertThat(entries.getFirst().revision()).isEqualTo(7);
        assertThat(catalog.auditType("not-compiled")).isNull();
    }

    @Test
    void readsTheLockedListingAndNeverRequiresItForInstalledDefinitions() {
        when(mapper.lockShared("link")).thenReturn(new PluginCatalogMapper.Row("link", false, null, null, null, null, null, 0, 10, false, null, null));
        assertThatThrownBy(() -> catalog.lockForWrite(List.of(new CardService.Create("link", "a", null, null, null)), List.of())).isInstanceOfSatisfying(RequestFailure.class,
                failure -> assertThat(failure.code()).isEqualTo("PLUGIN_NOT_LISTED"));
        verify(mapper).lockShared("link");
        assertThat(catalog.installedFor(List.of("link")).getFirst().defaultSize()).isEqualTo(new CardDefinition.Size(6, 1));
    }
}
