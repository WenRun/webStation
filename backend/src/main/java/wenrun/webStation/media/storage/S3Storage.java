package wenrun.webStation.media.storage;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.net.http.HttpClient;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import wenrun.webStation.media.storage.MediaStorageTypes.S3;

/**
 * S3 兼容对象存储（MinIO、OSS、COS、R2 等）：单请求 PUT/GET/DELETE，
 * 手写 SigV4 签名，支持 path-style 与虚拟主机两种寻址。图片消毒产物都很小，不做分片上传。
 */
final class S3Storage implements MediaStorage {
    private final S3 config;
    private final RestClient rest;

    S3Storage(S3 config) {
        this.config = config;
        // 出站统一秒级超时：远端缓慢时快速失败，不拖住上传线程或站点锁。
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(MediaStorageTypes.CONNECT_TIMEOUT_SECONDS)).build());
        factory.setReadTimeout(Duration.ofSeconds(MediaStorageTypes.READ_TIMEOUT_SECONDS));
        rest = RestClient.builder().requestFactory(factory).build();
    }

    @Override public String type() { return "s3"; }

    @Override
    public String put(String key, String contentType, byte[] bytes) {
        URI uri = target(key);
        S3Signer.Headers headers = sign("PUT", uri, bytes);
        try {
            rest.method(HttpMethod.PUT).uri(uri)
                    .header("Authorization", headers.authorization())
                    .header("x-amz-date", headers.amzDate())
                    .header("x-amz-content-sha256", headers.payloadHash())
                    .contentType(MediaType.valueOf(contentType))
                    .body(bytes)
                    .retrieve().toBodilessEntity();
            return key;
        } catch (RuntimeException failure) {
            throw new MediaStorageException("上传到 S3 失败", failure);
        }
    }

    @Override
    public byte[] get(String locator) {
        URI uri = target(locator);
        S3Signer.Headers headers = sign("GET", uri, new byte[0]);
        try {
            return rest.get().uri(uri)
                    .header("Authorization", headers.authorization())
                    .header("x-amz-date", headers.amzDate())
                    .header("x-amz-content-sha256", headers.payloadHash())
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == 404) return null;
                        if (response.getStatusCode().is2xxSuccessful()) return body(response);
                        throw new MediaStorageException("读取 S3 对象返回 " + status);
                    });
        } catch (MediaStorageException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new MediaStorageException("读取 S3 对象失败", failure);
        }
    }

    private static byte[] body(org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        try {
            return response.getBody().readAllBytes();
        } catch (IOException broken) {
            throw new MediaStorageException("读取 S3 响应失败", broken);
        }
    }

    @Override
    public void delete(String locator) {
        URI uri = target(locator);
        S3Signer.Headers headers = sign("DELETE", uri, new byte[0]);
        try {
            rest.method(HttpMethod.DELETE).uri(uri)
                    .header("Authorization", headers.authorization())
                    .header("x-amz-date", headers.amzDate())
                    .header("x-amz-content-sha256", headers.payloadHash())
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        // 对象不存在按成功处理，方便回收流程幂等重试。
                        if (status == 404 || response.getStatusCode().is2xxSuccessful()) return null;
                        throw new MediaStorageException("删除 S3 对象返回 " + status);
                    });
        } catch (MediaStorageException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new MediaStorageException("删除 S3 对象失败", failure);
        }
    }

    private S3Signer.Headers sign(String method, URI uri, byte[] payload) {
        // 签名结果依赖 host 头，必须按最终请求的 URI 计算（含虚拟主机寻址与非默认端口）；
        // x-amz-content-sha256 同时参与签名并作为请求头发送，防止负载被中途替换。
        var headers = new java.util.TreeMap<String, String>();
        headers.put("host", authority(uri));
        headers.put("x-amz-content-sha256", S3Signer.payloadHash(payload));
        return S3Signer.sign(method, uri.getRawPath(), headers, payload,
                config.accessKey(), config.secretKey(), config.region(), Instant.now());
    }

    /** path-style 为 endpoint/{bucket}/{key}，虚拟主机为 {bucket}.{endpoint 主机}/{key}。 */
    private URI target(String key) {
        URI base = URI.create(config.endpoint());
        String host = config.pathStyle() ? authority(base) : config.bucket() + "." + authority(base);
        String path = config.pathStyle() ? "/" + config.bucket() + "/" + key : "/" + key;
        return URI.create(base.getScheme() + "://" + host + path);
    }

    private static String authority(URI uri) {
        return uri.getPort() < 0 ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
    }
}
