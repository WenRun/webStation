package wenrun.webStation.layout;

/** 传输和存储都使用零基整数坐标，编辑器在界面上显示一基行列。 */
public record GridPosition(String cardId, int x, int y, int w, int h) {
}
