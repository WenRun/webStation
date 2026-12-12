package wenrun.webStation.layout;

import org.springframework.http.HttpStatus;
import wenrun.webStation.card.CardDefinition;
import wenrun.webStation.http.RequestFailure;

public final class GridRules {
    public static final int COLUMNS = 24;
    public static final int MAX_ROWS = 2_400;
    private final int[] occupied = new int[MAX_ROWS];

    public void place(GridPosition position, CardDefinition.Size minimum) {
        int x = position.x(), y = position.y(), w = position.w(), h = position.h();
        // 先判跨度，再用减法判断边界，避免整数溢出；半开区间允许恰好贴边。
        if (w <= 0 || h <= 0 || w > COLUMNS || h > MAX_ROWS || x < 0 || y < 0 || x > COLUMNS - w || y > MAX_ROWS - h) {
            throw invalid("GRID_BOUNDS", "卡片位置或尺寸超出 24 列画布范围。");
        }
        if (w < minimum.w() || h < minimum.h()) {
            throw invalid("GRID_MIN_SIZE", "卡片尺寸小于该组件允许的最小值。");
        }
        int mask = ((1 << w) - 1) << x;
        // 每行一个 24 位掩码，避免按卡片两两比较或创建几万个单元格对象。
        for (int row = y; row < y + h; row++) {
            if ((occupied[row] & mask) != 0) throw invalid("GRID_OVERLAP", "卡片位置有重叠，请调整后重试。");
        }
        for (int row = y; row < y + h; row++) occupied[row] |= mask;
    }

    static RequestFailure invalid(String code, String message) {
        return new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, code, message);
    }
}
