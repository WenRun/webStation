package wenrun.webStation.media.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class S3SignerTest {
    private static final String EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    /** AWS 官方「GET Object」示例向量（SigV4 文档），签名值取自文档原文。 */
    @Test
    void matchesAwsDocumentedGetObjectExample() {
        var headers = new TreeMap<String, String>();
        headers.put("host", "examplebucket.s3.amazonaws.com");
        headers.put("range", "bytes=0-9");
        headers.put("x-amz-content-sha256", EMPTY_SHA256);
        var signed = S3Signer.sign("GET", "/test.txt", headers, new byte[0], "AKIAIOSFODNN7EXAMPLE",
                "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY", "us-east-1", Instant.parse("2013-05-24T00:00:00Z"));
        assertThat(signed.authorization()).isEqualTo("AWS4-HMAC-SHA256 "
                + "Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request, "
                + "SignedHeaders=host;range;x-amz-content-sha256;x-amz-date, "
                + "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41");
        assertThat(signed.amzDate()).isEqualTo("20130524T000000Z");
        assertThat(signed.payloadHash()).isEqualTo(EMPTY_SHA256);
    }

    @Test
    void coversPayloadAndHeaderNamesInCanonicalRequest() {
        var base = new TreeMap<String, String>();
        base.put("host", "127.0.0.1:9000");
        base.put("x-amz-content-sha256", S3Signer.payloadHash("对象内容".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        byte[] payload = "对象内容".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var signed = S3Signer.sign("PUT", "/bucket/media/a/x.png", base, payload, "key", "secret", "ap-east-1",
                Instant.parse("2026-12-30T00:00:00Z"));
        // 签名头按名称排序，包含 x-amz-content-sha256 以防负载被中途替换。
        assertThat(signed.authorization()).contains("SignedHeaders=host;x-amz-content-sha256;x-amz-date");
        assertThat(signed.authorization()).contains("Credential=key/20261230/ap-east-1/s3/aws4_request");
        assertThat(signed.payloadHash()).hasSize(64).matches("[0-9a-f]{64}");
        // 同输入重复签名结果一致，便于排查代理重试。
        var again = S3Signer.sign("PUT", "/bucket/media/a/x.png", base, payload, "key", "secret", "ap-east-1",
                Instant.parse("2026-12-30T00:00:00Z"));
        assertThat(again.authorization()).isEqualTo(signed.authorization());
        // 负载不同则负载哈希与签名都不同。
        var other = S3Signer.sign("PUT", "/bucket/media/a/x.png", base, "另".getBytes(), "key", "secret", "ap-east-1",
                Instant.parse("2026-12-30T00:00:00Z"));
        assertThat(other.payloadHash()).isNotEqualTo(signed.payloadHash());
        assertThat(other.authorization()).isNotEqualTo(signed.authorization());
    }
}
