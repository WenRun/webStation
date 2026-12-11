package wenrun.webStation.layout;

import java.util.Arrays;

/** 从零开始重新排放公开跨度；不读取或返回任何私人网格的坐标。 */
final class PublicGrid {
    private final int[] ends = new int[GridRules.COLUMNS];
    private int previousX;
    private int previousY;

    GridPosition add(String id, int w, int h) {
        int bestX = 0;
        int bestY = Integer.MAX_VALUE;
        for (int x = 0; x <= ends.length - w; x++) {
            // 只能放在上一个已投影卡片之后；不回填到更早的行或列，保留公开卡片阅读顺序。
            int y = previousY + (x < previousX ? 1 : 0);
            for (int col = x; col < x + w; col++) y = Math.max(y, ends[col]);
            if (y < bestY) {
                bestX = x;
                bestY = y;
            }
        }
        // 每列只记录已放卡片的最下沿，跳过被占用行；开销为常量空间、每卡最多 24² 次比较。
        Arrays.fill(ends, bestX, bestX + w, bestY + h);
        previousX = bestX;
        previousY = bestY;
        return new GridPosition(id, bestX, bestY, w, h);
    }
}
