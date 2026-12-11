package wenrun.webStation.account;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 数据库实体，含密码哈希；对外响应应使用独立 DTO。 */
@TableName("users")
public class UserRow {
    @TableId(type = IdType.INPUT)
    private String id;
    private String username;
    private String usernameKey;
    private String passwordHash;
    private String role;
    private String status;
    private Long sessionEpoch;

    public UserRow() {
    }

    public static UserRow firstAdministrator(String id, String username, String usernameKey, String passwordHash) {
        return activeAccount(id, username, usernameKey, passwordHash, "ADMIN");
    }

    public static UserRow member(String id, String username, String usernameKey, String passwordHash) {
        return activeAccount(id, username, usernameKey, passwordHash, "MEMBER");
    }

    private static UserRow activeAccount(String id, String username, String usernameKey, String passwordHash, String role) {
        UserRow row = new UserRow();
        row.id = id;
        row.username = username;
        row.usernameKey = usernameKey;
        row.passwordHash = passwordHash;
        row.role = role;
        row.status = "ACTIVE";
        return row;
    }

    public String getId() { return id; }
    public String getUsername() { return username; }
    public String getUsernameKey() { return usernameKey; }
    public String getPasswordHash() { return passwordHash; }
    public String getRole() { return role; }
    public String getStatus() { return status; }
    public Long getSessionEpoch() { return sessionEpoch; }
}
