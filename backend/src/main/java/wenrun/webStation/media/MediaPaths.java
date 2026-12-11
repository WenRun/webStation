package wenrun.webStation.media;

import java.util.regex.Pattern;

/** 只用服务端随机 ID 构造访问地址，永远不透出磁盘路径。 */
public final class MediaPaths {
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");

    private MediaPaths() {}

    public static boolean validId(String id) { return id != null && ID.matcher(id).matches(); }

    public static String privateUrl(String id) { return validId(id) ? "/api/assets/" + id : null; }
}
