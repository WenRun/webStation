package wenrun.webStation.media;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.http.HttpStatus;
import wenrun.webStation.http.RequestFailure;

final class ImageSanitizer {
    private static final int MAX_SIDE = 4096;
    private static final long MAX_PIXELS = 4L * 1024 * 1024;
    static final int THUMBNAIL_SIDE = 160;
    static final int MAX_PNG_BYTES = 128 * 1024;
    private static final byte[] PNG = { (byte) 137, 80, 78, 71, 13, 10, 26, 10 };

    private ImageSanitizer() {}

    static final int DESKTOP_BYTES = 384 * 1024;
    static final int MOBILE_BYTES = 192 * 1024;

    static Image normalize(byte[] source, String declaredMime) {
        BufferedImage decoded = readSource(source, declaredMime, THUMBNAIL_SIDE);
        try { return thumbnail(decoded); } finally { decoded.flush(); }
    }

    static Background normalizeBackground(byte[] source, String declaredMime) {
        BufferedImage decoded = readSource(source, declaredMime, 1600);
        try {
            return new Background(jpeg(decoded, 1600, DESKTOP_BYTES), jpeg(decoded, 720, MOBILE_BYTES));
        } finally { decoded.flush(); }
    }

    private static BufferedImage readSource(byte[] source, String declaredMime, int preferredSide) {
        Format format = detect(source);
        if (!"application/octet-stream".equals(declaredMime) && !format.mime.equals(declaredMime)) {
            throw new RequestFailure(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "IMAGE_TYPE_MISMATCH", "图片内容与声明的格式不一致。");
        }
        if (format == Format.PNG) validatePng(source);
        if (format == Format.WEBP) validateWebp(source);
        if (format == Format.JPEG && ((source[source.length - 2] & 255) != 255 || (source[source.length - 1] & 255) != 217)) {
            throw invalidImage();
        }
        return decode(source, format, preferredSide);
    }

    private static Format detect(byte[] bytes) {
        if (bytes.length >= 8 && java.util.Arrays.equals(bytes, 0, 8, PNG, 0, 8)) return Format.PNG;
        if (bytes.length >= 5 && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255) return Format.JPEG;
        if (bytes.length >= 12 && "RIFF".equals(fourCc(bytes, 0)) && "WEBP".equals(fourCc(bytes, 8))) return Format.WEBP;
        throw new RequestFailure(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "INVALID_IMAGE_FORMAT", "仅支持静态 PNG、JPEG 或 WebP 图片。");
    }

    private static BufferedImage decode(byte[] bytes, Format format, int preferredSide) {
        var readers = ImageIO.getImageReadersByFormatName(format.reader);
        if (!readers.hasNext()) throw new IllegalStateException("缺少配置的图片解码器。");
        var reader = readers.next();
        var warning = new AtomicBoolean();
        reader.addIIOReadWarningListener((unused, message) -> warning.set(true));
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            // 不请求元数据；先检查尺寸再解码，且绝不把原始容器、ICC/EXIF 等数据提供给浏览器。
            reader.setInput(input, false, true);
            int w = reader.getWidth(0), h = reader.getHeight(0);
            requireDimensions(w, h);
            if (format == Format.JPEG && reader.getNumImages(true) != 1) throw animated();
            var options = reader.getDefaultReadParam();
            int sample = Math.max(1, Math.max(w, h) / preferredSide);
            options.setSourceSubsampling(sample, sample, 0, 0);
            var decoded = reader.read(0, options);
            if (decoded == null || warning.get()) {
                if (decoded != null) decoded.flush();
                throw invalidImage();
            }
            return decoded;
        } catch (RequestFailure expected) {
            throw expected;
        } catch (IOException | RuntimeException malformed) {
            throw invalidImage();
        } finally {
            reader.dispose();
        }
    }

    private static Image thumbnail(BufferedImage source) {
        double ratio = Math.min(1.0, (double) THUMBNAIL_SIDE / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
        int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));
        var raster = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = raster.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        var writer = ImageIO.getImageWritersByFormatName("png").next();
        var bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(output);
            writer.write(null, new IIOImage(raster, null, null), writer.getDefaultWriteParam());
            output.flush();
            if (bytes.size() > MAX_PNG_BYTES) throw invalidImage();
            return new Image(bytes.toByteArray(), width, height);
        } catch (IOException failure) {
            throw new IllegalStateException("不能生成头像缩略图。", failure);
        } finally {
            writer.dispose();
            raster.flush();
        }
    }

    private static Image jpeg(BufferedImage source, int edge, int maxBytes) {
        // 大图不使用原文件。两种有上限的版本独立降质，仍过大则逐级缩边。
        for (int side = Math.min(edge, Math.max(source.getWidth(), source.getHeight())); side >= 1; side = side * 3 / 4) {
            double scale = (double) side / Math.max(source.getWidth(), source.getHeight());
            int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
            var raster = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var graphics = raster.createGraphics();
            try {
                graphics.setColor(java.awt.Color.WHITE);
                graphics.fillRect(0, 0, width, height);
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                graphics.drawImage(source, 0, 0, width, height, null);
            } finally { graphics.dispose(); }
            try {
                for (float quality : new float[] { .85f, .70f, .55f }) {
                    var bytes = new ByteArrayOutputStream();
                    var writer = ImageIO.getImageWritersByFormatName("JPEG").next();
                    try (var output = new MemoryCacheImageOutputStream(bytes)) {
                        writer.setOutput(output);
                        var options = writer.getDefaultWriteParam();
                        options.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
                        options.setCompressionQuality(quality);
                        writer.write(null, new IIOImage(raster, null, null), options);
                        output.flush();
                        if (bytes.size() <= maxBytes) return new Image(bytes.toByteArray(), width, height);
                    } catch (IOException failed) {
                        throw new IllegalStateException("无法生成背景版本。", failed);
                    } finally { writer.dispose(); }
                }
            } finally { raster.flush(); }
        }
        throw invalidImage();
    }

    private static void validatePng(byte[] bytes) {
        // 仅检查容器块边界、CRC 和单帧条件；实际像素内容交由解码器校验。
        var crc = new CRC32();
        for (int i = 8; i + 12 <= bytes.length;) {
            long count = uint32(bytes, i, false);
            if (count > bytes.length - i - 12) throw invalidImage();
            int n = (int) count;
            String type = fourCc(bytes, i + 4);
            if (i == 8 && (!"IHDR".equals(type) || n != 13)) throw invalidImage();
            if ("acTL".equals(type) || "fcTL".equals(type) || "fdAT".equals(type)) throw animated();
            crc.reset();
            crc.update(bytes, i + 4, n + 4);
            if (crc.getValue() != uint32(bytes, i + 8 + n, false)) throw invalidImage();
            i += n + 12;
            if ("IEND".equals(type)) {
                if (n != 0 || i != bytes.length) throw invalidImage();
                return;
            }
        }
        throw invalidImage();
    }

    private static void validateWebp(byte[] bytes) {
        if (uint32(bytes, 4, true) + 8 != bytes.length) throw invalidImage();
        int current = 12, frames = 0, canvasW = 0, canvasH = 0, frameW = 0, frameH = 0;
        while (current + 8 <= bytes.length) {
            String type = fourCc(bytes, current);
            long n = uint32(bytes, current + 4, true);
            long end = current + 8L + n + (n & 1);
            if (end > bytes.length) throw invalidImage();
            if ("ANIM".equals(type) || "ANMF".equals(type)) throw animated();
            int data = current + 8;
            if ("VP8X".equals(type)) {
                if (n != 10 || current != 12) throw invalidImage();
                if ((bytes[data] & 2) != 0) throw animated();
                canvasW = 1 + uint24(bytes, data + 4);
                canvasH = 1 + uint24(bytes, data + 7);
                requireDimensions(canvasW, canvasH);
            } else if ("VP8 ".equals(type)) {
                if (n < 10 || (bytes[data] & 1) != 0 || (bytes[data + 3] & 255) != 0x9d
                        || bytes[data + 4] != 1 || bytes[data + 5] != 0x2a) throw invalidImage();
                frameW = (bytes[data + 6] & 255) | ((bytes[data + 7] & 63) << 8);
                frameH = (bytes[data + 8] & 255) | ((bytes[data + 9] & 63) << 8);
                requireDimensions(frameW, frameH);
                frames++;
            } else if ("VP8L".equals(type)) {
                if (n < 5 || bytes[data] != 0x2f) throw invalidImage();
                long header = uint32(bytes, data + 1, true);
                frameW = 1 + (int) (header & 0x3fff);
                frameH = 1 + (int) ((header >>> 14) & 0x3fff);
                requireDimensions(frameW, frameH);
                frames++;
            }
            current = (int) end;
        }
        // 画布与实际码流都预检；不能用小画布声明绕过内部帧的像素上限。
        if (current != bytes.length || frames != 1 || canvasW != 0 && (canvasW != frameW || canvasH != frameH)) throw invalidImage();
    }

    private static void requireDimensions(int w, int h) {
        if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE || (long) w * h > MAX_PIXELS) {
            throw new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "IMAGE_DIMENSIONS_EXCEEDED", "图片每边最多 4096 像素，总像素不得超过 4194304。");
        }
    }

    private static int uint24(byte[] source, int offset) {
        return (source[offset] & 255) | ((source[offset + 1] & 255) << 8) | ((source[offset + 2] & 255) << 16);
    }

    private static long uint32(byte[] source, int offset, boolean littleEndian) {
        long n = 0;
        for (int i = 0; i < 4; i++) n = (n << 8) | (source[offset + (littleEndian ? 3 - i : i)] & 255L);
        return n;
    }

    private static String fourCc(byte[] source, int offset) { return new String(source, offset, 4, StandardCharsets.US_ASCII); }

    private static RequestFailure invalidImage() {
        return new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_IMAGE", "图片损坏或无法读取，请选择另一张图片。");
    }

    private static RequestFailure animated() {
        return new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "ANIMATED_IMAGE", "不支持多帧或动画图片。");
    }

    record Image(byte[] bytes, int width, int height) {}
    record Background(Image desktop, Image mobile) {}

    private enum Format {
        PNG("image/png", "png"), JPEG("image/jpeg", "JPEG"), WEBP("image/webp", "WebP");
        final String mime;
        final String reader;
        Format(String mime, String reader) { this.mime = mime; this.reader = reader; }
    }
}
