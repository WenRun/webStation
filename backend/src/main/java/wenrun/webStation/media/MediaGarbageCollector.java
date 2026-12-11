package wenrun.webStation.media;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import wenrun.webStation.site.PublicSiteService;

@Component
@EnableScheduling
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class MediaGarbageCollector {
    private static final Logger log = LoggerFactory.getLogger(MediaGarbageCollector.class);
    private final MediaAssetMapper assets;
    private final MediaStore store;
    private final PublicSiteService site;
    private int bucket;

    MediaGarbageCollector(MediaAssetMapper assets, MediaStore store, PublicSiteService site) {
        this.assets = assets;
        this.store = store;
        this.site = site;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void sweep() {
        try {
            if (!site.schemaReady()) return;
            for (String id : assets.garbageCandidates()) {
                // 再次按最新引用条件删除登记并提交，再清文件；过期扫描绝不能撤销刚完成的绑定。
                if (assets.removeGarbage(id) == 1) store.remove(id);
            }
            String shard = Integer.toHexString(bucket++ & 15);
            // 崩溃遗留的未登记文件超过宽限期才查删，不碰其他目录或注册中资源。
            var oldestLive = Instant.now().minus(1, ChronoUnit.HOURS);
            store.reapOrphans(shard, new HashSet<>(assets.registeredInBucket(shard)), oldestLive);
        } catch (IOException | RuntimeException failure) {
            log.warn("暂未能回收孤立媒体资源（{}）。", failure.getClass().getSimpleName());
        }
    }
}
