package wenrun.webStation.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import wenrun.webStation.http.RequestFailure;

class ImageSanitizerTest {
    @Test
    void decodesPngJpegAndWebpAndOnlyEmitsBoundedPng() throws Exception {
        var png = ImageSanitizer.normalize(ImageFixture.raster("png", 320, 240), "image/png");
        var jpeg = ImageSanitizer.normalize(ImageFixture.raster("jpeg", 240, 320), "image/jpeg");
        var webp = ImageSanitizer.normalize(ImageFixture.webp(), "image/webp");
        assertThat(png.width()).isEqualTo(160);
        assertThat(png.height()).isEqualTo(120);
        assertThat(jpeg.width()).isEqualTo(120);
        assertThat(jpeg.height()).isEqualTo(160);
        assertThat(webp.width()).isEqualTo(32);
        assertThat(webp.height()).isEqualTo(24);
        for (var output : new ImageSanitizer.Image[] { png, jpeg, webp }) {
            assertThat(output.bytes()).startsWith((byte) 137, (byte) 80, (byte) 78, (byte) 71);
            assertThat(output.bytes().length).isLessThanOrEqualTo(ImageSanitizer.MAX_PNG_BYTES);
            assertThat(ImageIO.read(new ByteArrayInputStream(output.bytes())).getWidth()).isEqualTo(output.width());
        }
    }

    @Test
    void reencodesPixelsWithoutOriginalMetadata() throws Exception {
        byte[] input = insertPngChunk(ImageFixture.raster("png", 48, 32), "tEXt",
                "note\0original-private-comment".getBytes(StandardCharsets.ISO_8859_1));
        var output = ImageSanitizer.normalize(input, "application/octet-stream");
        assertThat(new String(output.bytes(), StandardCharsets.ISO_8859_1)).doesNotContain("original-private-comment", "tEXt");
        assertThat(output.width()).isEqualTo(48);
    }

    @Test
    void rejectsNonImagesSpoofedMimeAndBrokenContainers() throws Exception {
        byte[] png = ImageFixture.raster("png", 32, 24);
        expect("INVALID_IMAGE_FORMAT", "<svg/>".getBytes(StandardCharsets.US_ASCII), "image/png");
        expect("IMAGE_TYPE_MISMATCH", png, "image/jpeg");
        expect("INVALID_IMAGE", Arrays.copyOf(png, png.length - 5), "image/png");
        expect("INVALID_IMAGE", Arrays.copyOf(ImageFixture.webp(), 30), "image/webp");
        png[31] ^= 1;
        expect("INVALID_IMAGE", png, "image/png");
    }

    @Test
    void rejectsAnimatedContainersAndOversizeDimensions() throws Exception {
        byte[] png = ImageFixture.raster("png", 32, 24);
        expect("ANIMATED_IMAGE", insertPngChunk(png, "acTL", new byte[] {0, 0, 0, 2, 0, 0, 0, 0}), "image/png");
        expect("IMAGE_DIMENSIONS_EXCEEDED", ImageFixture.raster("png", 4097, 1), "image/png");
        expect("IMAGE_DIMENSIONS_EXCEEDED", ImageFixture.raster("png", 2049, 2049), "image/png");
    }

    private static void expect(String code, byte[] data, String declared) {
        assertThatThrownBy(() -> ImageSanitizer.normalize(data, declared))
                .isInstanceOfSatisfying(RequestFailure.class, failure -> assertThat(failure.code()).isEqualTo(code));
    }

    private static byte[] insertPngChunk(byte[] source, String code, byte[] payload) throws Exception {
        byte[] type = code.getBytes(StandardCharsets.US_ASCII);
        var crc = new CRC32();
        crc.update(type);
        crc.update(payload);
        var bytes = new ByteArrayOutputStream();
        var output = new DataOutputStream(bytes);
        output.write(source, 0, 33);
        output.writeInt(payload.length);
        output.write(type);
        output.write(payload);
        output.writeInt((int) crc.getValue());
        output.write(source, 33, source.length - 33);
        return bytes.toByteArray();
    }
}
