package wenrun.webStation.account;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AccountSessionMapper {
    // 不读取密码哈希；只从已启用且会话代数匹配的账号解析本人工作区。
    @Select("""
            SELECT u.id AS userId, u.username, u.role, w.id AS workspaceId, u.session_epoch AS sessionEpoch,
                   p.avatar_asset_id AS avatarAssetId, COALESCE(own.display_name, brand.display_name) AS siteName,
                   CASE WHEN own.logo_asset_id IS NOT NULL THEN CONCAT('/api/assets/', own.logo_asset_id)
                        ELSE CONCAT('/api/public/assets/', brand.logo_asset_id) END AS siteLogoUrl
            FROM users u
            JOIN workspaces w ON w.owner_user_id = u.id
            LEFT JOIN user_profiles p ON p.user_id = u.id
            LEFT JOIN site_appearance brand ON brand.id = 1
            LEFT JOIN workspace_appearance own ON own.workspace_id = w.id AND u.role <> 'ADMIN'
            WHERE u.id = #{userId} AND u.status = 'ACTIVE' AND u.session_epoch = #{epoch}
            """)
    SessionIdentity findActiveIdentity(@Param("userId") String userId, @Param("epoch") long epoch);

    // 在修改个人资料的事务中与账号停用、改密等写入串行化。
    @Select("SELECT id FROM users WHERE id = #{userId} AND status = 'ACTIVE' AND session_epoch = #{epoch} FOR UPDATE")
    String lockActiveAccount(@Param("userId") String userId, @Param("epoch") long epoch);

    @Select("SELECT id FROM users WHERE id = #{userId} AND role = 'ADMIN' AND status = 'ACTIVE' AND session_epoch = #{epoch} FOR UPDATE")
    String lockActiveAdministrator(@Param("userId") String userId, @Param("epoch") long epoch);
}
