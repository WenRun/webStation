package wenrun.webStation.media;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;

public final class ImageFixture {
    private ImageFixture() {}

    public static byte[] webp() {
        // 本地 Chromium Canvas 生成的 32×24 单帧色块；移除样本生成器附加的 ICC 容器信息。
        return Base64.getDecoder().decode("UklGRkgAAABXRUJQVlA4IDwAAABQAwCdASogABgAPl0qkkYjoqGhKAgAcAuJZQB2APwAAIMoIAD+34A//+k2eJs8TZ8kj//5BcsLriMAAAA=");
    }

    public static byte[] raster(String format, int width, int height) throws IOException {
        var raster = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = raster.createGraphics();
        try {
            g.setColor(new Color(30, 97, 194));
            g.fillRect(0, 0, width, height);
        } finally { g.dispose(); }
        var stream = new ByteArrayOutputStream();
        if (!ImageIO.write(raster, format, stream)) throw new IOException("No test image writer");
        return stream.toByteArray();
    }
}
