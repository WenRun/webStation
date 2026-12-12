package wenrun.webStation.transfer;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ImportJobMapper {
    String FIELDS = "id, base_revision, payload_sha256, size_bytes, state, result_revision, card_count, placed_count, icon_count, expires_at <= CURRENT_TIMESTAMP(6)";

    @Select("SELECT " + FIELDS + " FROM import_jobs WHERE id = #{id} AND workspace_id = #{workspace} AND actor_user_id = #{actor}")
    Job findOwned(@Param("id") String id, @Param("workspace") String workspace, @Param("actor") String actor);

    @Select("SELECT " + FIELDS + " FROM import_jobs WHERE id = #{id} AND workspace_id = #{workspace} AND actor_user_id = #{actor} FOR UPDATE")
    Job lockOwned(@Param("id") String id, @Param("workspace") String workspace, @Param("actor") String actor);

    @Select("SELECT id FROM import_jobs WHERE workspace_id = #{workspace} AND actor_user_id = #{actor} AND state = 'PREVIEWED'")
    List<String> ownedPending(@Param("workspace") String workspace, @Param("actor") String actor);

    @Delete("DELETE FROM import_jobs WHERE workspace_id = #{workspace} AND actor_user_id = #{actor} AND state = 'PREVIEWED'")
    int deleteOwnedPending(@Param("workspace") String workspace, @Param("actor") String actor);

    @Select("SELECT COUNT(*) FROM import_jobs WHERE workspace_id = #{workspace}")
    long countWorkspace(@Param("workspace") String workspace);

    @Select("SELECT COUNT(*), COALESCE(SUM(size_bytes), 0) FROM import_jobs")
    Usage usage();

    @Insert("""
            INSERT INTO import_jobs (id, workspace_id, actor_user_id, base_revision, payload_sha256, size_bytes, state,
                                     card_count, placed_count, icon_count, expires_at)
            VALUES (#{job.id}, #{workspace}, #{actor}, #{job.baseRevision}, #{job.digest}, #{job.sizeBytes}, 'PREVIEWED',
                    #{job.cardCount}, #{job.placedCount}, #{job.iconCount}, DATE_ADD(CURRENT_TIMESTAMP(6), INTERVAL 15 MINUTE))
            """)
    int insertPreview(@Param("job") Job job, @Param("workspace") String workspace, @Param("actor") String actor);

    @Update("""
            UPDATE import_jobs SET state = 'COMMITTED', size_bytes = 0, result_revision = #{revision},
                                   expires_at = DATE_ADD(CURRENT_TIMESTAMP(6), INTERVAL 15 MINUTE)
            WHERE id = #{id} AND workspace_id = #{workspace} AND actor_user_id = #{actor} AND state = 'PREVIEWED'
            """)
    int markCommitted(@Param("id") String id, @Param("workspace") String workspace, @Param("actor") String actor,
                      @Param("revision") long revision);

    @Select("SELECT id FROM import_jobs WHERE expires_at <= CURRENT_TIMESTAMP(6) ORDER BY expires_at, id LIMIT 32")
    List<String> expiredIds();

    @Delete("DELETE FROM import_jobs WHERE id = #{id} AND expires_at <= CURRENT_TIMESTAMP(6)")
    int deleteExpired(@Param("id") String id);

    @Select("SELECT id FROM import_jobs WHERE state = 'PREVIEWED'")
    List<String> stagedIds();

    record Job(String id, long baseRevision, String digest, int sizeBytes, String state, Long resultRevision,
               int cardCount, int placedCount, int iconCount, boolean expired) {
        boolean committed() { return "COMMITTED".equals(state); }
    }
    record Usage(long jobs, long bytes) {}
}
