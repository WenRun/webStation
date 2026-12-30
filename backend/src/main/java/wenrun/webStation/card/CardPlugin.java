package wenrun.webStation.card;

import tools.jackson.databind.JsonNode;

/** 随应用编译的插件负责模板、配置规范化与公开投影；所有权、配额和存储由平台负责。 */
public interface CardPlugin {
    CardDefinition definition();

    JsonNode normalize(JsonNode config);

    /** 访客工作区写入时校验规范化配置，个人工作区专属的字段不能写入站点。 */
    default void validateGuest(JsonNode config) {}

    /** 仅对访客工作区已放置的实例调用，按白名单重建响应，不透传原始配置。 */
    JsonNode publicFields(JsonNode config);
}
