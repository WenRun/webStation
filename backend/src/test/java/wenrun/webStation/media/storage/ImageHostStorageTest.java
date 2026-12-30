package wenrun.webStation.media.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ImageHostStorageTest {
    private static final byte[] PAYLOAD = "图床上传内容".getBytes(StandardCharsets.UTF_8);
    private HttpServer server;

    @AfterEach
    void stop() { if (server != null) server.stop(0); }

    @Test
    void uploadsMultipartAndResolvesUrlFromResponse() throws Exception {
        var violations = new AtomicReference<String>();
        var seenUpload = new AtomicReference<String>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/api/upload", exchange -> {
            try {
                var token = exchange.getRequestHeaders().getFirst("Authorization");
                var contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                byte[] body = exchange.getRequestBody().readAllBytes();
                seenUpload.set(new String(body, StandardCharsets.UTF_8));
                if (!"Bearer tok-123".equals(token) || contentType == null || !contentType.startsWith("multipart/form-data")) {
                    violations.set("令牌头或 multipart 类型不符");
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                byte[] json = ("{\"status\":true,\"data\":{\"links\":{\"url\":\"http://127.0.0.1:" + port
                        + "/img/" + UUID.randomUUID() + ".png\"}}}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, json.length);
                try (var out = exchange.getResponseBody()) { out.write(json); }
            } catch (IOException ignored) {
                // 网络中断不影响断言。
            }
        });
        server.createContext("/img/", exchange -> {
            try {
                byte[] bytes = "托管图片字节".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                try (var out = exchange.getResponseBody()) { out.write(bytes); }
            } catch (IOException ignored) {
                // 同上。
            }
        });
        server.start();
        var storage = new ImageHostStorage(new MediaStorageTypes.ImageHost(
                "http://127.0.0.1:" + port + "/api/upload", "file", "Authorization", "Bearer tok-123",
                "data.links.url"), JsonMapper.builder().build());
        String locator = storage.put("media/a/x.png", "image/png", PAYLOAD);
        assertThat(locator).startsWith("http://127.0.0.1:" + port + "/img/");
        assertThat(seenUpload.get()).contains("name=\"file\";").contains("filename=\"image.png\"");
        assertThat(storage.get(locator)).isNotNull();
        assertThat(storage.canDelete()).isFalse();
        assertThatThrownBy(() -> storage.delete(locator)).isInstanceOf(MediaStorageException.class);
        assertThat(violations.get()).isNull();
    }

    @Test
    void rejectsResponsesWithoutUsableUrl() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/api/upload", exchange -> {
            byte[] json = "{\"status\":false,\"message\":\"denied\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, json.length);
            try (var out = exchange.getResponseBody()) { out.write(json); }
        });
        server.start();
        var storage = new ImageHostStorage(new MediaStorageTypes.ImageHost(
                "http://127.0.0.1:" + port + "/api/upload", "file", "Authorization", "Bearer tok-123",
                "data.links.url"), JsonMapper.builder().build());
        assertThatThrownBy(() -> storage.put("media/a/x.png", "image/png", PAYLOAD))
                .isInstanceOf(MediaStorageException.class);
    }
}
