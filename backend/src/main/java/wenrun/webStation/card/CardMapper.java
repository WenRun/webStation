package wenrun.webStation.card;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CardMapper extends BaseMapper<CardRow> {
    List<CardService.Summary> findPage(@Param("workspaceId") String workspaceId, @Param("type") String type,
                                      @Param("query") String query, @Param("offset") int offset, @Param("limit") int limit);

    CardService.Counts countPlacement(@Param("workspaceId") String workspaceId);

    @Select("SELECT DISTINCT type FROM card_instances WHERE workspace_id = #{workspaceId}")
    List<String> usedTypes(@Param("workspaceId") String workspaceId);

    default List<CardRow> findWorkspaceCards(String workspaceId) {
        return selectList(Wrappers.<CardRow>lambdaQuery().eq(CardRow::getWorkspaceId, workspaceId)
                .orderByAsc(CardRow::getId));
    }

    default List<CardRow> findWorkspaceCardsByIds(String workspaceId, Collection<String> ids) {
        // 空引用不能退化为查询整个工作区，尤其是未放置任何卡片的个人首页。
        if (ids.isEmpty()) return List.of();
        return selectList(Wrappers.<CardRow>lambdaQuery().eq(CardRow::getWorkspaceId, workspaceId)
                .in(CardRow::getId, ids));
    }

    /** 仅在已锁定本人工区的恢复事务中调用；图标引用随旧卡片删除。 */
    @Delete("DELETE FROM card_instances WHERE workspace_id = #{workspaceId}")
    int deleteWorkspaceCards(@Param("workspaceId") String workspaceId);

    int insertNewCards(@Param("rows") List<CardRow> rows);

    Usage measureUsage(@Param("workspaceId") String workspaceId);

    int updateDetails(CardRow row);

    record Usage(long cardCount, long dataBytes) {}
}
