package wenrun.webStation.media.storage;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import wenrun.webStation.media.storage.MediaStorageTypes.WebDav;

/**
 * WebDAV 存储（Alist、Nextcloud 等）：对象键拼在配置的基础路径后，PUT/GET/DELETE，
 * 目录按需 MKCOL（失败忽略，多数服务器允许直接多级 PUT）。
 */
final class WebDavStorage implements MediaStorage {
    private final WebDav config;
    private final RestClient rest;
    private final URI base;
    private final Set<String> preparedDirectories = new HashSet<>();

    WebDavStorage(WebDav config) {
        this.config = config;
        String normalized = config.baseUrl().endsWith("/") ? config.baseUrl() : config.baseUrl() + "/";
        this.base = URI.create(normalized);
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(MediaStorageTypes.CONNECT_TIMEOUT_SECONDS)).build());
        factory.setReadTimeout(Duration.ofSeconds(MediaStorageTypes.READ_TIMEOUT_SECONDS));
        rest = RestClient.builder().requestFactory(factory).build();
    }

    @Override public String type() { return "webdav"; }

    @Override
    public String put(String key, String contentType, byte[] bytes) {
        prepareDirectories(key);
        try {
            rest.put().uri(resolve(key))
                    .headers(this::auth)
                    .contentType(MediaType.valueOf(contentType))
                    .body(bytes)
                    .retrieve().toBodilessEntity();
            return key;
        } catch (RuntimeException failure) {
            throw new MediaStorageException("上传到 WebDAV 失败", failure);
        }
    }

    @Override
    public byte[] get(String locator) {
        try {
            return rest.get().uri(resolve(locator))
                    .headers(this::auth)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == 404) return null;
                        if (response.getStatusCode().is2xxSuccessful()) return body(response);
                        throw new MediaStorageException("读取 WebDAV 对象返回 " + status);
                    });
        } catch (MediaStorageException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new MediaStorageException("读取 WebDAV 对象失败", failure);
        }
    }

    @Override
    public void delete(String locator) {
        try {
            rest.method(HttpMethod.DELETE).uri(resolve(locator))
                    .headers(this::auth)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        // 对象不存在按成功处理，方便回收流程幂等重试。
                        if (status == 404 || response.getStatusCode().is2xxSuccessful()) return null;
                        throw new MediaStorageException("删除 WebDAV 对象返回 " + status);
                    });
        } catch (MediaStorageException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new MediaStorageException("删除 WebDAV 对象失败", failure);
        }
    }

    /** 对象键的逐段目录在首次写入前尝试创建；已尝试过的目录不重复请求。 */
    private void prepareDirectories(String key) {
        var segments = key.split("/");
        var directory = new StringBuilder();
        // 最后一段是对象本身，只需准备其父目录链。
        for (int i = 0; i < segments.length - 1; i++) {
            if (directory.length() > 0 || !segments[i].isEmpty()) {
                if (directory.length() > 0) directory.append('/');
                directory.append(segments[i]);
            }
            String path = directory.toString();
            if (path.isEmpty() || !preparedDirectories.add(path)) continue;
            mkcolQuietly(path);
        }
    }

    private void mkcolQuietly(String path) {
        try {
            rest.method(HttpMethod.valueOf("MKCOL")).uri(resolve(path))
                    .headers(this::auth).retrieve().toBodilessEntity();
        } catch (RuntimeException ignored) {
            // 目录已存在（405）或服务器自动建目录时都会失败，交给后续 PUT 验证真实结果。
        }
    }

    /** 定位符是相对基础路径的对象键；逐段做 URL 编码，保留键里的安全字符。 */
    private URI resolve(String key) {
        String encoded = URLEncoder.encode(key, StandardCharsets.UTF_8).replace("%2F", "/");
        return base.resolve(encoded);
    }

    private void auth(org.springframework.http.HttpHeaders headers) {
        if (!config.username().isEmpty()) headers.setBasicAuth(config.username(), config.password(), StandardCharsets.UTF_8);
    }

    private static byte[] body(org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        try {
            return response.getBody().readAllBytes();
        } catch (IOException broken) {
            throw new MediaStorageException("读取 WebDAV 响应失败", broken);
        }
    }
}
