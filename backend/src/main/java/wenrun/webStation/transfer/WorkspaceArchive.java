package wenrun.webStation.transfer;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** 备份是独立的版本化数据格式，不能直接序列化工作区实体和所有者。 */
record WorkspaceArchive(String format, int formatVersion, int columns, List<Card> cards, List<Position> layout,
                        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Asset> assets) {
    record Card(String ref, String type, int configVersion, String title, String style, JsonNode config,
                @JsonInclude(JsonInclude.Include.NON_NULL) JsonNode appearance,
                @JsonInclude(JsonInclude.Include.NON_NULL) String iconRef) {}
    record Position(String cardRef, int x, int y, int w, int h) {}
    record Asset(String ref, String contentType, String data) {}
}
