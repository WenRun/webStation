package wenrun.webStation.media.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class S3StorageTest {
    private static final byte[] PAYLOAD = "图床测试对象内容".getBytes(StandardCharsets.UTF_8);
    private HttpServer server;

    @AfterEach
    void stop() { if (server != null) server.stop(0); }

    @Test
    void roundTripsObjectsWithSignedPathStyleRequests() throws Exception {
        var store = new ConcurrentHashMap<String, byte[]>();
        var violations = new AtomicReference<String>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                var path = exchange.getRequestURI().getPath();
                if (!path.startsWith("/mybucket/media/")) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                var auth = exchange.getRequestHeaders().getFirst("Authorization");
                if (auth == null || !auth.matches("AWS4-HMAC-SHA256 Credential=mykey/[0-9]{8}/us-east-1/s3/aws4_request, "
                        + "SignedHeaders=host;x-amz-content-sha256;x-amz-date, Signature=[0-9a-f]{64}")) {
                    violations.set("Authorization 结构不符合 SigV4：" + auth);
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                switch (exchange.getRequestMethod()) {
                    case "PUT" -> {
                        byte[] body = exchange.getRequestBody().readAllBytes();
                        // x-amz-content-sha256 必须与实际负载一致，防止传输中被替换。
                        if (!hash(body).equals(exchange.getRequestHeaders().getFirst("x-amz-content-sha256"))) {
                            violations.set("负载哈希与 x-amz-content-sha256 不一致");
                            exchange.sendResponseHeaders(400, -1);
                            return;
                        }
                        store.put(path, body);
                        exchange.sendResponseHeaders(200, -1);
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
                // 客户端提前断开等情况，不影响断言。
            }
        });
        server.start();
        var storage = new S3Storage(new MediaStorageTypes.S3("http://127.0.0.1:" + server.getAddress().getPort(),
                "us-east-1", "mybucket", "mykey", "mysecret", true));
        String key = "media/a/" + UUID.randomUUID() + ".png";
        assertThat(violations.get()).isNull();
        assertThat(storage.put(key, "image/png", PAYLOAD)).isEqualTo(key);
        assertThat(storage.get(key)).isEqualTo(PAYLOAD);
        assertThat(storage.get("media/a/" + UUID.randomUUID() + ".png")).isNull();
        storage.delete(key);
        assertThat(storage.get(key)).isNull();
        // 对象已不存在时按成功处理，回收流程可以幂等重试。
        storage.delete(key);
        assertThat(violations.get()).isNull();
    }

    @Test
    void surfacesServerErrorsAsStorageExceptions() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> exchange.sendResponseHeaders(500, -1));
        server.start();
        var storage = new S3Storage(new MediaStorageTypes.S3("http://127.0.0.1:" + server.getAddress().getPort(),
                "us-east-1", "mybucket", "mykey", "mysecret", true));
        assertThatThrownBy(() -> storage.put("media/a/" + UUID.randomUUID() + ".png", "image/png", PAYLOAD))
                .isInstanceOf(MediaStorageException.class);
        assertThatThrownBy(() -> storage.get("media/a/" + UUID.randomUUID() + ".png"))
                .isInstanceOf(MediaStorageException.class);
    }

    private static String hash(byte[] bytes) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            var out = new StringBuilder();
            for (byte b : digest.digest(bytes)) out.append(String.format("%02x", b));
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
