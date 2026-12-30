package wenrun.webStation.media.storage;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.media.storage.MediaStorageTypes.ImageHost;

/**
 * 自建图床 API（兰空图床、EasyImages 等）的通用适配：按可配端点做 multipart 上传，
 * 用点分 JSON 路径从响应里提取公网 URL 作为定位符。这类图床普遍没有删除接口，
 * {@link #canDelete()} 恒为 false，回收只清登记、保留远端文件。
 */
final class ImageHostStorage implements MediaStorage {
    private final ImageHost config;
    private final JsonMapper json;
    private final RestClient rest;

    ImageHostStorage(ImageHost config, JsonMapper json) {
        this.config = config;
        this.json = json;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(MediaStorageTypes.CONNECT_TIMEOUT_SECONDS)).build());
        factory.setReadTimeout(Duration.ofSeconds(MediaStorageTypes.READ_TIMEOUT_SECONDS));
        rest = RestClient.builder().requestFactory(factory).build();
    }

    @Override public String type() { return "imagehost"; }

    @Override public boolean canDelete() { return false; }

    @Override
    public String put(String key, String contentType, byte[] bytes) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add(config.fileField(), new ByteArrayResource(bytes) {
            @Override public String getFilename() { return "image" + ("image/jpeg".equals(contentType) ? ".jpg" : ".png"); }
        });
        try {
            byte[] response = rest.post().uri(config.uploadUrl())
                    .headers(headers -> {
                        if (!config.token().isEmpty()) headers.set(config.tokenHeader(), config.token());
                    })
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(form)
                    .retrieve().body(byte[].class);
            return url(json.readTree(response));
        } catch (MediaStorageException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new MediaStorageException("上传到图床失败", failure);
        }
    }

    @Override
    public byte[] get(String locator) {
        try {
            return rest.get().uri(locator)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == 404) return null;
                        if (response.getStatusCode().is2xxSuccessful()) return response.getBody().readAllBytes();
                        throw new MediaStorageException("读取图床对象返回 " + status);
                    });
        } catch (MediaStorageException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new MediaStorageException("读取图床对象失败", failure);
        }
    }

    @Override
    public void delete(String locator) {
        throw new MediaStorageException("图床不支持按定位符删除");
    }

    /** 按点分路径取字符串，且必须是 http(s) 地址；图床返回错误结构时定位为上传失败。 */
    private String url(JsonNode node) {
        JsonNode current = node;
        for (String segment : config.urlField().split("\\.")) {
            current = current == null ? null : current.path(segment);
        }
        String url = current == null || !current.isString() ? null : current.stringValue();
        if (url == null || url.isBlank() || !url.startsWith("http://") && !url.startsWith("https://")) {
            throw new MediaStorageException("图床响应里没有可用的图片地址");
        }
        return url;
    }
}
