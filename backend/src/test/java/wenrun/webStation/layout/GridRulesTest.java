package wenrun.webStation.layout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import wenrun.webStation.card.CardDefinition;
import wenrun.webStation.http.RequestFailure;

class GridRulesTest {
    private static final CardDefinition.Size MIN = new CardDefinition.Size(4, 1);

    @Test
    void acceptsTouchingEdgesAndTheLastCellOfTheCanvas() {
        var grid = new GridRules();
        grid.place(new GridPosition("top", 0, 0, 24, 1), MIN);
        grid.place(new GridPosition("left", 0, 1, 20, 2399), MIN);
        grid.place(new GridPosition("right", 20, 2399, 4, 1), MIN);
    }

    @Test
    void rejectsIntersectionAcrossRowsButKeepsExistingOccupancy() {
        var grid = new GridRules();
        grid.place(new GridPosition("a", 0, 1, 6, 2), MIN);
        assertError(grid, new GridPosition("b", 5, 0, 4, 2), "GRID_OVERLAP");
        grid.place(new GridPosition("c", 6, 0, 4, 3), MIN);
    }

    @Test
    void rejectsOutOfRangeIntegersBeforeShiftingAndChecksPluginMinimum() {
        var grid = new GridRules();
        assertError(grid, new GridPosition("a", Integer.MAX_VALUE, 0, 6, 1), "GRID_BOUNDS");
        assertError(grid, new GridPosition("b", 0, 2399, 6, 2), "GRID_BOUNDS");
        assertError(grid, new GridPosition("c", 0, 0, 25, 1), "GRID_BOUNDS");
        assertError(grid, new GridPosition("d", 0, 0, 3, 1), "GRID_MIN_SIZE");
    }

    private static void assertError(GridRules grid, GridPosition pos, String code) {
        assertThatThrownBy(() -> grid.place(pos, MIN)).isInstanceOfSatisfying(RequestFailure.class, failure -> {
            assertThat(failure.status().value()).isEqualTo(422);
            assertThat(failure.code()).isEqualTo(code);
        });
    }
}
