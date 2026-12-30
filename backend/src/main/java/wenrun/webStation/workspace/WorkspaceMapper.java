package wenrun.webStation.workspace;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface WorkspaceMapper extends BaseMapper<WorkspaceRow> {
    // 两条路径都要求无个人归属，站点指针异常时不得退回任何个人空间。
    String GUEST_SQL = """
            SELECT w.id, w.revision FROM site_settings s
            JOIN workspaces w ON w.id = s.publishing_workspace_id
            WHERE s.id = 1 AND w.owner_user_id IS NULL
            """;

    record Guest(String id, long revision) {}

    @Select(GUEST_SQL)
    Guest findGuest();

    @Select(GUEST_SQL + " FOR UPDATE")
    Guest lockGuest();

    @Update("UPDATE workspaces SET revision = revision + 1 WHERE id = #{id} AND owner_user_id IS NULL AND revision = #{revision}")
    int advanceGuest(@Param("id") String id, @Param("revision") long revision);


    @Select("SELECT revision FROM workspaces WHERE id = #{id} AND owner_user_id = #{ownerId}")
    Long findOwnedRevision(@Param("id") String id, @Param("ownerId") String ownerId);

    // 卡片和后续布局写入以工作区行锁串行化，读到最新提交的修订号。
    @Select("SELECT revision FROM workspaces WHERE id = #{id} AND owner_user_id = #{ownerId} FOR UPDATE")
    Long lockOwnedRevision(@Param("id") String id, @Param("ownerId") String ownerId);

    @Update("UPDATE workspaces SET revision = revision + 1 WHERE id = #{id} AND owner_user_id = #{ownerId} AND revision = #{revision}")
    int advanceRevision(@Param("id") String id, @Param("ownerId") String ownerId, @Param("revision") long revision);
}
