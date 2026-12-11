package wenrun.webStation.layout;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PublicGridTest {
    @Test
    void packsPublicSpansAtTheTopLeftWithoutOutOfOrderBackfill() {
        var grid = new PublicGrid();
        assertThat(grid.add("wide", 18, 2)).isEqualTo(new GridPosition("wide", 0, 0, 18, 2));
        assertThat(grid.add("second", 8, 1)).isEqualTo(new GridPosition("second", 0, 2, 8, 1));
        // 虽然第一行右边还有 6 列，后续卡片不会回填到第二张卡之前。
        assertThat(grid.add("third", 6, 3)).isEqualTo(new GridPosition("third", 8, 2, 6, 3));
        assertThat(grid.add("end", 4, 1)).isEqualTo(new GridPosition("end", 14, 2, 4, 1));
    }

    @Test
    void allowsUnevenPublicHeightsWithoutOverlappingSpans() {
        var grid = new PublicGrid();
        grid.add("tall", 6, 10);
        grid.add("short", 18, 1);
        assertThat(grid.add("new", 18, 1)).isEqualTo(new GridPosition("new", 6, 1, 18, 1));
        assertThat(grid.add("full", 24, 1)).isEqualTo(new GridPosition("full", 0, 10, 24, 1));
    }
}
