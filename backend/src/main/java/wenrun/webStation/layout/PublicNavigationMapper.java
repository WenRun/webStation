package wenrun.webStation.layout;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import tools.jackson.databind.JsonNode;

@Mapper
public interface PublicNavigationMapper {
    // 无工作区或账号参数：来源完全由独立站点工作区和当前已保存布局确定。
    List<Candidate> findPublishedCards();

    record Candidate(String id, String type, String title, String style, int configVersion, JsonNode config, JsonNode appearance, int x, int y, int w, int h) {}
}
