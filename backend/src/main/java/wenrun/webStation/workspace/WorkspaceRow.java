package wenrun.webStation.workspace;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("workspaces")
public class WorkspaceRow {
    @TableId(type = IdType.INPUT)
    private String id;
    private String ownerUserId;

    public WorkspaceRow() {
    }

    public WorkspaceRow(String id, String ownerUserId) {
        this.id = id;
        this.ownerUserId = ownerUserId;
    }

    public String getId() { return id; }
    public String getOwnerUserId() { return ownerUserId; }
}
