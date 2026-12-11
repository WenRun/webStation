package wenrun.webStation.card;

import tools.jackson.databind.JsonNode;

/** 随应用编译的插件只定义模板和规范化配置；所有权、配额和存储由平台负责。 */
public interface CardPlugin {
    CardDefinition definition();

    JsonNode normalize(JsonNode config);
}
