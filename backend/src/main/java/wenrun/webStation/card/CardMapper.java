package wenrun.webStation.card;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface CardMapper extends BaseMapper<CardRow> {
    List<CardService.Summary> findPage(@Param("workspaceId") String workspaceId, @Param("type") String type,
                                      @Param("query") String query, @Param("offset") int offset, @Param("limit") int limit);

    Usage measureUsage(@Param("workspaceId") String workspaceId);

    int updateDetails(CardRow row);

    record Usage(long cardCount, long dataBytes) {}
}
