package wenrun.webStation.account;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AccountSessionMapper {
    // 不读取密码哈希；只从已启用且会话代数匹配的账号解析本人工作区。
    @Select("""
            SELECT u.id AS userId, u.username, u.role, w.id AS workspaceId, u.session_epoch AS sessionEpoch
            FROM users u
            JOIN workspaces w ON w.owner_user_id = u.id
            WHERE u.id = #{userId} AND u.status = 'ACTIVE' AND u.session_epoch = #{epoch}
            """)
    SessionIdentity findActiveIdentity(@Param("userId") String userId, @Param("epoch") long epoch);
}
