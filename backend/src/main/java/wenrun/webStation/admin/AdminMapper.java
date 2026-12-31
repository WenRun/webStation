package wenrun.webStation.admin;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AdminMapper {
    // 单例记录不存在时返回 null，由服务层按站点未就绪处理。
    @Select("SELECT registration_open FROM site_settings WHERE id = 1")
    Boolean siteSettings();

    @Update("UPDATE site_settings SET registration_open = #{open} WHERE id = 1")
    void updateSite(@Param("open") boolean open);

    // 写入的是已通过校验并保留原密钥的完整 JSON 对象，字符串由 media/storage 包序列化。
    @Update("UPDATE site_settings SET media_storage = #{json} WHERE id = 1")
    void updateMediaStorage(@Param("json") String json);

    @Update("UPDATE site_settings SET qweather_settings = #{json} WHERE id = 1")
    void updateQWeather(@Param("json") String json);

    // 仅列出允许出现在管理后台的字段；查询字符串不是 LIKE 通配符。
    @Select("""
            SELECT id, username, role, status, created_at AS createdAt
            FROM users
            WHERE #{prefix} = '' OR LOCATE(#{prefix}, username_key) > 0
            ORDER BY created_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<UserSummary> users(@Param("prefix") String prefix, @Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT id, username, role, status, created_at AS createdAt FROM users WHERE id = #{id} FOR UPDATE")
    UserSummary lockUser(@Param("id") String id);

    @Select("SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND status = 'ACTIVE'")
    int activeAdminCount();

    // 启用中的站点管理员最多取两行：账号列表只需要区分「恰好一个」和「不止一个」。
    @Select("SELECT id FROM users WHERE role = 'ADMIN' AND status = 'ACTIVE' ORDER BY id LIMIT 2")
    List<String> activeAdminIds();

    @Update("UPDATE users SET status = #{status}, session_epoch = session_epoch + 1 WHERE id = #{id}")
    void updateStatus(@Param("id") String id, @Param("status") String status);

    @Update("UPDATE users SET session_epoch = session_epoch + 1 WHERE id = #{id}")
    void revokeSessions(@Param("id") String id);

    @Insert("""
            INSERT INTO admin_audit (id, actor_user_id, actor_username, action, target_user_id, outcome, result_code, request_id, target_plugin_type)
            VALUES (#{id}, #{actorId}, #{actorName}, #{action}, #{targetId}, #{outcome}, #{code}, #{requestId}, #{pluginType})
            """)
    void addAudit(@Param("id") String id, @Param("actorId") String actorId, @Param("actorName") String actorName,
                  @Param("action") String action, @Param("targetId") String targetId, @Param("outcome") String outcome,
                  @Param("code") String code, @Param("requestId") String requestId, @Param("pluginType") String pluginType);

    @Select("""
            SELECT a.id, a.actor_username AS actorUsername, a.action, u.username AS targetUsername,
                   a.outcome, a.result_code AS resultCode, a.request_id AS requestId, a.created_at AS createdAt, a.target_plugin_type AS targetPluginType
            FROM admin_audit a LEFT JOIN users u ON u.id = a.target_user_id
            ORDER BY a.created_at DESC, a.id DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<AuditEntry> audit(@Param("limit") int limit, @Param("offset") int offset);

    record UserSummary(String id, String username, String role, String status, Instant createdAt) {}
    record AuditEntry(String id, String actorUsername, String action, String targetUsername, String outcome,
                      String resultCode, String requestId, Instant createdAt, String targetPluginType) {}
}
