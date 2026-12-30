package wenrun.webStation.media.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class RemoteMediaCacheTest {
    private static byte[] payload(int size, byte seed) {
        var bytes = new byte[size];
        java.util.Arrays.fill(bytes, seed);
        return bytes;
    }

    @Test
    void cachesUntilExpiry() throws InterruptedException {
        var cache = new RemoteMediaCache(0);
        byte[] bytes = payload(16, (byte) 1);
        cache.put("a:p", bytes);
        assertThat(cache.get("a:p")).isNull(); // TTL 为 0 时立即过期
        var live = new RemoteMediaCache(60);
        live.put("a:p", bytes);
        assertThat(live.get("a:p")).isEqualTo(bytes);
        assertThat(live.get("a:m")).isNull();
    }

    @Test
    void evictsByEntryCount() {
        var cache = new RemoteMediaCache(RemoteMediaCache.TTL_SECONDS);
        for (int i = 0; i <= RemoteMediaCache.MAX_ENTRIES; i++) {
            cache.put("k" + i, payload(8, (byte) i));
        }
        // 超出条数上限后最早的键被逐出，最新键保留。
        assertThat(cache.get("k0")).isNull();
        assertThat(cache.get("k" + RemoteMediaCache.MAX_ENTRIES)).isNotNull();
    }

    @Test
    void evictsByBudgetAndSkipsOversizedEntries() {
        var cache = new RemoteMediaCache(RemoteMediaCache.TTL_SECONDS);
        byte[] big = payload(1024, (byte) 1);
        for (int i = 0; i < 4; i++) cache.put("big" + i, big);
        // 单条超过总预算的条目直接不缓存。
        cache.put("huge", new byte[RemoteMediaCache.MAX_BYTES + 1]);
        assertThat(cache.get("huge")).isNull();
        cache.put("small", "小图".getBytes(StandardCharsets.UTF_8));
        assertThat(cache.get("small")).isNotNull();
    }
}
