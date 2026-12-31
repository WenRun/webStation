package wenrun.webStation.card;

import java.util.List;

/** 内置插件的只读模板元数据，不包含任何个人实例的资料。 */
public record CardDefinition(String type, String releaseVersion, int configVersion, String name, String description,
                             String icon, List<Style> styles, String defaultStyle, Size defaultSize, Size minSize) {
    public CardDefinition {
        styles = List.copyOf(styles);
        if (styles.isEmpty() || styles.stream().noneMatch(s -> s.id().equals(defaultStyle)))
            throw new IllegalArgumentException("插件缺少默认款式：" + type);
        // 每个插件统一按独立模板或普通配色注册，避免混用时漏掉款式，或创建无法再次读取的卡片。
        boolean independent = styles.getFirst().defaultSize() != null;
        for (var style : styles) {
            if ((style.defaultSize() != null) != independent || (style.minSize() != null) != independent
                    || independent && (!style.minSize().fits(minSize) || !style.defaultSize().fits(style.minSize())))
                throw new IllegalArgumentException("插件款式尺寸定义不一致：" + type + "." + style.id());
        }
    }

    /** 有独立尺寸的款式注册为模板；单纯配色仍属于同一个模板。 */
    public record Style(String id, String label, String description, Size defaultSize, Size minSize) {
        public Style(String id, String label) { this(id, label, null, null, null); }
        public Style(String id, String label, String description, int w, int h, int minW, int minH) {
            this(id, label, description, new Size(w, h), new Size(minW, minH));
        }
    }

    public boolean split() { return styles.getFirst().defaultSize() != null; }

    public String templateId(String style) {
        return split() ? type + "." + (style == null ? defaultStyle : style) : type;
    }

    public Size minimum(String style) {
        return styles.stream().filter(s -> s.id().equals(style) && s.minSize() != null)
                .map(Style::minSize).findFirst().orElse(minSize);
    }
    public record Size(int w, int h) {
        private boolean fits(Size minimum) { return w >= minimum.w() && h >= minimum.h(); }
    }
}
