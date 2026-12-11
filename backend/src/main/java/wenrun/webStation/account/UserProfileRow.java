package wenrun.webStation.account;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 联系方式为本人私有数据，不用于登录或找回密码。 */
@TableName("user_profiles")
public class UserProfileRow {
    @TableId(type = IdType.INPUT)
    private String id;
    private String userId;
    private String email;
    private String phone;
    private String avatarAssetId;

    public UserProfileRow() {}

    UserProfileRow(String id, String userId, String email, String phone, String avatarAssetId) {
        this.id = id;
        this.userId = userId;
        this.email = email;
        this.phone = phone;
        this.avatarAssetId = avatarAssetId;
    }

    public String getUserId() { return userId; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public String getAvatarAssetId() { return avatarAssetId; }
}
