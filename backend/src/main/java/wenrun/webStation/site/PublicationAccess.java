package wenrun.webStation.site;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.http.RequestFailure;

@Component
public class PublicationAccess {
    private final SiteMapper site;

    public PublicationAccess(SiteMapper site) { this.site = site; }

    public boolean canPublish(SessionIdentity identity) {
        return "ADMIN".equals(identity.role()) && identity.workspaceId().equals(site.selectPublishingWorkspace());
    }

    /** 在变更公开许可的事务内先锁定展示来源，随后才校验账号及锁定工作区。 */
    public void lockPublishingWorkspace(SessionIdentity identity) {
        if (!"ADMIN".equals(identity.role()) || !identity.workspaceId().equals(site.readPublishingWorkspaceForShare())) {
            throw new RequestFailure(HttpStatus.FORBIDDEN, "PUBLISHING_FORBIDDEN", "只有站点展示工作区的管理员可以设置公开状态。");
        }
    }
}
