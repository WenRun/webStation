package wenrun.webStation.card;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import wenrun.webStation.http.RequestFailure;

@Component
public class CardPluginRegistry {
    private final Map<String, CardPlugin> byType;
    private final List<CardDefinition> definitions;

    public CardPluginRegistry(List<CardPlugin> plugins) {
        var registered = new LinkedHashMap<String, CardPlugin>();
        for (CardPlugin plugin : plugins) {
            String type = plugin.definition().type();
            // 同一标识对应已持久化的数据契约，不能让加载顺序决定实际使用的实现。
            if (registered.putIfAbsent(type, plugin) != null) {
                throw new IllegalStateException("重复的内置卡片类型：" + type);
            }
        }
        byType = Map.copyOf(registered);
        definitions = registered.values().stream().map(CardPlugin::definition)
                .sorted(Comparator.comparing(CardDefinition::type)).toList();
    }

    public List<CardDefinition> definitions() {
        return definitions;
    }

    public Optional<CardPlugin> find(String type) {
        return Optional.ofNullable(byType.get(type));
    }

    CardPlugin require(String type) {
        CardPlugin plugin = byType.get(type);
        if (plugin == null) {
            throw new RequestFailure(HttpStatus.BAD_REQUEST, "UNSUPPORTED_CARD_TYPE", "不支持所选卡片类型。");
        }
        return plugin;
    }
}
