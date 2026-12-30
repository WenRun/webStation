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

    // 仅在整页发布事务内使用；即便传错参数，也不能清理个人资料。
    @Delete("""
            DELETE c FROM card_instances c
            JOIN workspaces w ON w.id = c.workspace_id AND w.owner_user_id IS NULL
            JOIN site_settings s ON s.id = 1 AND s.publishing_workspace_id = w.id
            LEFT JOIN layout_items p ON p.workspace_id = w.id AND p.card_id = c.id
            WHERE c.workspace_id = #{workspaceId} AND p.id IS NULL
            """)
    int deleteUnplacedGuestCards(@Param("workspaceId") String workspaceId);

    int insertPositions(@Param("workspaceId") String workspaceId, @Param("rows") List<PositionRow> rows);

    record PositionRow(String id, GridPosition position) {}
}
