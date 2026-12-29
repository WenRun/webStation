package wenrun.webStation.card;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import tools.jackson.databind.JsonNode;

@TableName(value = "card_instances", autoResultMap = true)
public class CardRow {
    @TableId(type = IdType.INPUT)
    private String id;
    private String workspaceId;
    private String type;
    private int configVersion;
    private String title;
    private String style;
    private boolean isPublic;
    @TableField(typeHandler = CardConfigTypeHandler.class)
    private JsonNode config;
    @TableField(typeHandler = CardConfigTypeHandler.class)
    private JsonNode appearance;
    private int dataBytes;
    private String iconAssetId;

    public CardRow() {}

    CardRow(String workspaceId, CardService.Card card, int dataBytes) {
        this.id = card.id();
        this.workspaceId = workspaceId;
        this.type = card.type();
        this.configVersion = card.configVersion();
        this.title = card.title();
        this.style = card.style();
        this.isPublic = card.isPublic();
        this.config = card.config();
        this.appearance = card.appearance();
        this.dataBytes = dataBytes;
    }

    public String getId() { return id; }
    public String getWorkspaceId() { return workspaceId; }
    public String getType() { return type; }
    public int getConfigVersion() { return configVersion; }
    public String getTitle() { return title; }
    public String getStyle() { return style; }
    public boolean getIsPublic() { return isPublic; }
    public JsonNode getConfig() { return config; }
    public JsonNode getAppearance() { return appearance; }
    public int getDataBytes() { return dataBytes; }
    public String getIconAssetId() { return iconAssetId; }

    /** 恢复创建的同工作区图标；不从公开或本人卡片 DTO 暴露原存储引用。 */
    public void bindRestoredIcon(String assetId) { this.iconAssetId = assetId; }

    public CardService.Card toCard() {
        return new CardService.Card(id, type, configVersion, title, style, isPublic, config, appearance);
    }
}
