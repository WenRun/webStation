package wenrun.webStation.layout;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface LayoutMapper {
    List<GridPosition> findSavedPositions(@Param("workspaceId") String workspaceId);

    @Delete("DELETE FROM layout_items WHERE workspace_id = #{workspaceId}")
    int deleteWorkspacePositions(@Param("workspaceId") String workspaceId);

    @Delete("DELETE FROM layout_items WHERE workspace_id = #{workspaceId} AND card_id = #{cardId}")
    int deleteCardPosition(@Param("workspaceId") String workspaceId, @Param("cardId") String cardId);

    int insertPositions(@Param("workspaceId") String workspaceId, @Param("rows") List<PositionRow> rows);

    record PositionRow(String id, GridPosition position) {}
}
