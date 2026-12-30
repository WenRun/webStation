package wenrun.webStation.media.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class WebDavStorageTest {
    private static final byte[] PAYLOAD = "WebDAV 测试对象".getBytes(StandardCharsets.UTF_8);
    private HttpServer server;

    @AfterEach
    void stop() { if (server != null) server.stop(0); }

    @Test
    void roundTripsObjectsWithBasicAuth() throws Exception {
        var store = new ConcurrentHashMap<String, byte[]>();
        var violations = new AtomicReference<String>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var context = server.createContext("/", exchange -> {
            try {
                var path = exchange.getRequestURI().getPath();
                var auth = exchange.getRequestHeaders().getFirst("Authorization");
                String expected = "Basic " + Base64.getEncoder().encodeToString("user:pass".getBytes(StandardCharsets.UTF_8));
                if (!expected.equals(auth)) {
                    violations.set("Basic 认证头不符：" + auth);
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                switch (exchange.getRequestMethod()) {
                    case "MKCOL" -> exchange.sendResponseHeaders(405, -1); // 目录已存在，客户端应忽略
                    case "PUT" -> {
                        store.put(path, exchange.getRequestBody().readAllBytes());
                        exchange.sendResponseHeaders(201, -1);
                    }
                    case "GET" -> {
                        var bytes = store.get(path);
                        if (bytes == null) { exchange.sendResponseHeaders(404, -1); return; }
                        exchange.sendResponseHeaders(200, bytes.length);
                        try (var out = exchange.getResponseBody()) { out.write(bytes); }
                    }
                    case "DELETE" -> {
                        store.remove(path);
                        exchange.sendResponseHeaders(204, -1);
                    }
                    default -> exchange.sendResponseHeaders(405, -1);
                }
            } catch (IOException ignored) {
                // 网络中断不影响断言。
            }
        });
        server.start();
        // baseUrl 故意不带尾斜杠，验证归一化。
        var storage = new WebDavStorage(new MediaStorageTypes.WebDav(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/dav", "user", "pass"));
        String key = "media/a/" + UUID.randomUUID() + ".jpg";
        assertThat(violations.get()).isNull();
        assertThat(storage.put(key, "image/jpeg", PAYLOAD)).isEqualTo(key);
        assertThat(store).containsKey("/dav/" + key);
        assertThat(storage.get(key)).isEqualTo(PAYLOAD);
        assertThat(storage.get("media/a/" + UUID.randomUUID() + ".png")).isNull();
        storage.delete(key);
        assertThat(storage.get(key)).isNull();
        storage.delete(key);
        assertThat(violations.get()).isNull();
    }

    @Test
    void surfacesServerErrorsAsStorageExceptions() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> exchange.sendResponseHeaders(500, -1));
        server.start();
        var storage = new WebDavStorage(new MediaStorageTypes.WebDav(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/", "", ""));
        assertThatThrownBy(() -> storage.put("media/a/x.png", "image/png", PAYLOAD))
                .isInstanceOf(MediaStorageException.class);
    }
}
