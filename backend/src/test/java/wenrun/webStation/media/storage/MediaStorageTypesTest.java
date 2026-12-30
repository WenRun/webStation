package wenrun.webStation.media.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.http.RequestFailure;

class MediaStorageTypesTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String S3_JSON = """
            {"backend":"s3","s3":{"endpoint":"http://127.0.0.1:9000","region":"ap-east-1",
             "bucket":"my-bucket","accessKey":"key","secretKey":"secret","pathStyle":true}}""";

    @Test
    void parsesAndRoundTripsStoredJson() {
        var config = MediaStorageTypes.parse(JSON.readTree(S3_JSON));
        assertThat(config.backend()).isEqualTo("s3");
        assertThat(config.s3().endpoint()).isEqualTo("http://127.0.0.1:9000");
        assertThat(config.s3().pathStyle()).isTrue();
        MediaStorageTypes.validate(config);
        var roundTrip = MediaStorageTypes.parse(JSON.readTree(MediaStorageTypes.storedJson(config).toString()));
        assertThat(roundTrip).isEqualTo(config);
    }

    @Test
    void fillsDefaultsAndRejectsUnknownOrMalformedFields() {
        // 分节缺省字段填充默认值。
        var config = MediaStorageTypes.parse(JSON.readTree("""
                {"backend":"s3","s3":{"endpoint":"https://s3.example.com","bucket":"bkt1",
                 "accessKey":"k","secretKey":"s"}}"""));
        assertThat(config.s3().region()).isEqualTo("us-east-1");
        assertThat(config.s3().pathStyle()).isTrue();

        for (String bad : new String[] {
                // 未知顶层键与未知分节键一律拒绝，防止夹带。
                "{\"backend\":\"none\",\"extra\":1}",
                "{\"backend\":\"s3\",\"s3\":{\"endpoint\":\"https://s3.example.com\",\"bucket\":\"b1\",\"accessKey\":\"k\",\"secretKey\":\"s\",\"hack\":1}}",
                // backend 取值受限。
                "{\"backend\":\"ftp\"}",
                // URL 形状、桶名与 JSON 路径校验。
                "{\"backend\":\"s3\",\"s3\":{\"endpoint\":\"ftp://x\",\"bucket\":\"b1\",\"accessKey\":\"k\",\"secretKey\":\"s\"}}",
                "{\"backend\":\"s3\",\"s3\":{\"endpoint\":\"https://s3.example.com\",\"bucket\":\"Bad_Bucket\",\"accessKey\":\"k\",\"secretKey\":\"s\"}}",
                "{\"backend\":\"imagehost\",\"imagehost\":{\"uploadUrl\":\"https://h.example.com/up\",\"token\":\"t\",\"urlField\":\"data..url\"}}",
                // 激活后端缺少密钥。
                "{\"backend\":\"s3\",\"s3\":{\"endpoint\":\"https://s3.example.com\",\"bucket\":\"bkt1\",\"accessKey\":\"k\"}}"}) {
            // 非法样例可能在解析或激活校验阶段被拒，两处都算通过。
            assertThatThrownBy(() -> MediaStorageTypes.validate(MediaStorageTypes.parse(JSON.readTree(bad))))
                    .isInstanceOf(RequestFailure.class)
                    .extracting(f -> ((RequestFailure) f).code()).isEqualTo("MEDIA_STORAGE_INVALID");
        }
    }

    @Test
    void mergeKeepsStoredSecretsWhenBlankAndValidateRequiresThemForActiveBackend() {
        var old = MediaStorageTypes.parse(JSON.readTree(S3_JSON));
        // 管理页回传脱敏视图（无 secretKey 字段）→ 合并保留旧密钥。
        var masked = MediaStorageTypes.parse(JSON.readTree("""
                {"backend":"s3","s3":{"endpoint":"http://127.0.0.1:9000","region":"ap-east-1",
                 "bucket":"my-bucket","accessKey":"key","pathStyle":true}}"""));
        var merged = MediaStorageTypes.merge(old, masked);
        assertThat(merged.s3().secretKey()).isEqualTo("secret");
        MediaStorageTypes.validate(merged);

        // 无旧值时激活后端缺密钥必须失败。
        var fresh = MediaStorageTypes.merge(MediaStorageTypes.Config.empty(), masked);
        assertThatThrownBy(() -> MediaStorageTypes.validate(fresh)).isInstanceOf(RequestFailure.class)
                .extracting(f -> ((RequestFailure) f).code()).isEqualTo("MEDIA_STORAGE_INVALID");
    }

    @Test
    void maskedJsonNeverCarriesSecretValues() {
        var config = MediaStorageTypes.parse(JSON.readTree("""
                {"backend":"webdav","webdav":{"baseUrl":"https://dav.example.com/","username":"u","password":"pw"}}"""));
        var masked = MediaStorageTypes.maskedJson(config).toString();
        assertThat(masked).doesNotContain("pw").contains("\"passwordSet\":true");
        var withToken = MediaStorageTypes.parse(JSON.readTree("""
                {"backend":"imagehost","imagehost":{"uploadUrl":"https://h.example.com/up","fileField":"file",
                 "tokenHeader":"Authorization","token":"tok-123","urlField":"data.url"}}"""));
        var tokenMasked = MediaStorageTypes.maskedJson(withToken).toString();
        assertThat(tokenMasked).doesNotContain("\"token\":\"tok-123\"").contains("\"tokenSet\":true");
        // 未配置密钥时布尔值为 false。
        var blank = MediaStorageTypes.parse(JSON.readTree("""
                {"backend":"none"}"""));
        assertThat(MediaStorageTypes.maskedJson(blank).toString()).isEqualTo("{\"backend\":\"none\"}");
    }

    @Test
    void writesLocatorArrays() {
        assertThat(MediaStorageTypes.writeLocators(java.util.List.of("a", "b"))).isEqualTo("[\"a\",\"b\"]");
        assertThat(MediaStorageTypes.writeLocators(java.util.List.of("a"))).isEqualTo("[\"a\"]");
        assertThat(MediaStorageTypes.writeLocators(java.util.List.of())).isEqualTo("[]");
    }
}
