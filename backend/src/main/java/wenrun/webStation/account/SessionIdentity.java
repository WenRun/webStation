package wenrun.webStation.account;

/** 本次请求的授权身份，由服务端查库解析，不作为响应 DTO。 */
public record SessionIdentity(String userId, String username, String role, String workspaceId, long sessionEpoch) {
    public Viewer viewer() {
        return new Viewer(username);
    }

    public SessionView sessionView() {
        return new SessionView(username, "ADMIN".equals(role));
    }

    public record Viewer(String username) {}
    public record SessionView(String username, boolean canManageSite) {}
}
