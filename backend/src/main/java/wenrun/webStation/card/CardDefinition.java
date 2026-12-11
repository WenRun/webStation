package wenrun.webStation.card;

import java.util.List;

/** 内置插件的只读模板元数据，不包含任何个人实例的资料。 */
public record CardDefinition(String type, String releaseVersion, int configVersion, String name, String description,
                             String icon, List<Style> styles, String defaultStyle, Size defaultSize, Size minSize) {
    public CardDefinition {
        styles = List.copyOf(styles);
    }

    public record Style(String id, String label) {}
    public record Size(int w, int h) {}
}
