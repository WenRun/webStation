package wenrun.webStation.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import wenrun.webStation.media.MediaPaths;

/** 本次请求的授权身份，由服务端查库解析，不作为响应 DTO。 */
public record SessionIdentity(String userId, String username, String role, String workspaceId, long sessionEpoch, String avatarAssetId) {
    public Viewer viewer() {
        return new Viewer(username, MediaPaths.privateUrl(avatarAssetId));
    }

    public SessionView sessionView() {
        return new SessionView(username, "ADMIN".equals(role), MediaPaths.privateUrl(avatarAssetId));
    }

    public record Viewer(String username, @JsonInclude(JsonInclude.Include.NON_NULL) String avatarUrl) {}
    public record SessionView(String username, boolean canManageSite, @JsonInclude(JsonInclude.Include.NON_NULL) String avatarUrl) {}
}
