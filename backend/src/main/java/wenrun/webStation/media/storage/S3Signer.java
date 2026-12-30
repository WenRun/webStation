package wenrun.webStation.media.storage;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 手写 AWS Signature Version 4 签名，覆盖 S3 兼容存储的 PUT/GET/DELETE 单对象请求，
 * 不引入云厂商 SDK。签名头按名称排序后参与规范请求，x-amz-date 由本类注入；
 * 与 AWS 官方文档示例向量对齐（见 S3SignerTest）。
 */
final class S3Signer {
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final String ALGORITHM = "AWS4-HMAC-SHA256";
    private static final DateTimeFormatter AMZ_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private S3Signer() {}

    record Headers(String authorization, String amzDate, String payloadHash) {}

    /**
     * 生成签名请求头。headers 是除 x-amz-date 外需要参与签名的头（键必须已是小写）；
     * 查询串恒为空。返回的 authorization/amzDate/payloadHash 由调用方原样设置为请求头。
     */
    static Headers sign(String method, String path, Map<String, String> headers, byte[] payload,
                        String accessKey, String secretKey, String region, Instant now) {
        String amzDate = AMZ_FORMAT.format(now);
        String date = amzDate.substring(0, 8);
        String payloadHash = sha256Hex(payload);
        var canonical = new TreeMap<>(headers);
        canonical.put("x-amz-date", amzDate);
        var canonicalHeaders = new StringBuilder();
        canonical.forEach((name, value) -> canonicalHeaders.append(name).append(':').append(value).append('\n'));
        String signedHeaders = String.join(";", canonical.keySet());
        String canonicalRequest = String.join("\n", method, path, "", canonicalHeaders.toString(), signedHeaders, payloadHash);
        String scope = date + "/" + region + "/s3/aws4_request";
        String stringToSign = String.join("\n", ALGORITHM, amzDate, scope,
                sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8)));
        String signature = hex(hmac(signingKey(secretKey, date, region), stringToSign));
        String authorization = ALGORITHM + " Credential=" + accessKey + "/" + scope
                + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;
        return new Headers(authorization, amzDate, payloadHash);
    }

    /** 负载 SHA256 十六进制；调用方把它同时作为 x-amz-content-sha256 请求头与签名头。 */
    static String payloadHash(byte[] payload) { return sha256Hex(payload); }

    private static byte[] signingKey(String secretKey, String date, String region) {
        byte[] kDate = hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), date);
        byte[] kRegion = hmac(kDate, region);
        return hmac(hmac(kRegion, "s3"), "aws4_request");
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException impossible) {
            throw new IllegalStateException("JDK 缺少 HmacSHA256", impossible);
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("JDK 缺少 SHA-256", impossible);
        }
    }

    private static String hex(byte[] bytes) {
        var out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(HEX[(b >> 4) & 0xf]).append(HEX[b & 0xf]);
        }
        return out.toString();
    }
}
