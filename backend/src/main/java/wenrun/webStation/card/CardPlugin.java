package wenrun.webStation.card;

import tools.jackson.databind.JsonNode;

/** 随应用编译的插件负责模板、配置规范化与公开投影；所有权、配额和存储由平台负责。 */
public interface CardPlugin {
    CardDefinition definition();

    JsonNode normalize(JsonNode config);

    /** 仅对已授权且已放置的实例调用；新建白名单对象，不能返回或透传私人配置。 */
    JsonNode publicFields(JsonNode config);
}
