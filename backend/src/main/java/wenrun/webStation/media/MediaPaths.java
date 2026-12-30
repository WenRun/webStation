package wenrun.webStation.media;

import java.util.regex.Pattern;

/** 只用服务端随机 ID 构造访问地址，永远不透出磁盘路径。 */
public final class MediaPaths {
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");

    private MediaPaths() {}

    public static boolean validId(String id) { return id != null && ID.matcher(id).matches(); }

    public static String privateUrl(String id) { return validId(id) ? "/api/assets/" + id : null; }

    /**
     * 外部存储的对象键：与本地盘同构的 media/&lt;首字符&gt;/&lt;id&gt;&lt;扩展名&gt;。
     * 键只由服务端随机 ID 派生，不使用任何用户输入。
     */
    public static String objectKey(String id, boolean background, boolean mobile) {
        if (!validId(id)) throw new IllegalArgumentException("无效的媒体标识。");
        String suffix = mobile ? "-mobile.jpg" : background ? ".jpg" : ".png";
        return "media/" + id.charAt(0) + "/" + id + suffix;
    }
}
