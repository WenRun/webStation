package wenrun.webStation.account;

import com.fasterxml.jackson.annotation.JsonInclude;
import wenrun.webStation.media.MediaPaths;

/** 本次请求的授权身份，由服务端查库解析，不作为响应 DTO。 */
public record SessionIdentity(String userId, String username, String role, String workspaceId, long sessionEpoch,
                              String avatarAssetId, String siteName, String siteLogoUrl) {
    public String avatarUrl() { return MediaPaths.privateUrl(avatarAssetId); }

    public Viewer viewer() { return new Viewer(username, avatarUrl(), siteName, siteLogoUrl); }

    public SessionView sessionView() { return new SessionView(username, "ADMIN".equals(role), avatarUrl(), siteName, siteLogoUrl); }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Viewer(String username, String avatarUrl, String siteName, String siteLogoUrl) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SessionView(String username, boolean canManageSite, String avatarUrl, String siteName, String siteLogoUrl) {}
}
