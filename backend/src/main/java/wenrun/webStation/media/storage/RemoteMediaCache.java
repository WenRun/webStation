package wenrun.webStation.media.storage;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 远端图片读取的有界进程缓存：经本站代理的下发路径每次都要回源图床，
 * 用小容量 LRU + 限时失效把连续访问挡在出站请求之外。有界（条数与总字节）防止图片体占满堆内存。
 */
public class RemoteMediaCache {
    static final int MAX_ENTRIES = 64;
    static final int MAX_BYTES = 32 * 1024 * 1024;
    static final long TTL_SECONDS = 600;

    private final Map<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
            return size() > MAX_ENTRIES;
        }
    };
    private final long ttlSeconds;
    private long cachedBytes;

    public RemoteMediaCache() { this(TTL_SECONDS); }

    /** 测试用短 TTL，验证过期语义。 */
    RemoteMediaCache(long ttlSeconds) { this.ttlSeconds = ttlSeconds; }

    /** 命中返回字节；过期条目按未命中处理并清除。 */
    public synchronized byte[] get(String key) {
        var entry = entries.get(key);
        if (entry == null) return null;
        if (entry.at().plusSeconds(ttlSeconds).isBefore(Instant.now())) {
            entries.remove(key);
            cachedBytes -= entry.bytes().length;
            return null;
        }
        return entry.bytes();
    }

    public synchronized void put(String key, byte[] bytes) {
        if (bytes.length > MAX_BYTES) return;
        var previous = entries.put(key, new Entry(bytes, Instant.now()));
        cachedBytes += bytes.length - (previous == null ? 0 : previous.bytes().length);
        // 单张图片受消毒上限约束，超限逐条淘汰到预算内即可。
        while (cachedBytes > MAX_BYTES && entries.size() > 1) {
            var eldest = entries.keySet().iterator().next();
            cachedBytes -= entries.remove(eldest).bytes().length;
        }
    }

    public synchronized void clear() {
        entries.clear();
        cachedBytes = 0;
    }

    private record Entry(byte[] bytes, Instant at) {}
}
