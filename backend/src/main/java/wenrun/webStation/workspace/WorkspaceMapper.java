package wenrun.webStation.workspace;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface WorkspaceMapper extends BaseMapper<WorkspaceRow> {
    @Select("SELECT revision FROM workspaces WHERE id = #{id} AND owner_user_id = #{ownerId}")
    Long findOwnedRevision(@Param("id") String id, @Param("ownerId") String ownerId);

    // 卡片和后续布局写入以工作区行锁串行化，读到最新提交的修订号。
    @Select("SELECT revision FROM workspaces WHERE id = #{id} AND owner_user_id = #{ownerId} FOR UPDATE")
    Long lockOwnedRevision(@Param("id") String id, @Param("ownerId") String ownerId);

    @Update("UPDATE workspaces SET revision = revision + 1 WHERE id = #{id} AND owner_user_id = #{ownerId} AND revision = #{revision}")
    int advanceRevision(@Param("id") String id, @Param("ownerId") String ownerId, @Param("revision") long revision);
}
