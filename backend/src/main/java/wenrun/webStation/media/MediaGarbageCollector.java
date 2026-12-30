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
import wenrun.webStation.media.storage.MediaStorageService;
import wenrun.webStation.site.PublicSiteService;

@Component
@EnableScheduling
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class MediaGarbageCollector {
    private static final Logger log = LoggerFactory.getLogger(MediaGarbageCollector.class);
    private final MediaAssetMapper assets;
    private final MediaStore store;
    private final MediaStorageService storage;
    private final PublicSiteService site;
    private int bucket;

    MediaGarbageCollector(MediaAssetMapper assets, MediaStore store, MediaStorageService storage, PublicSiteService site) {
        this.assets = assets;
        this.store = store;
        this.storage = storage;
        this.site = site;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void sweep() {
        try {
            if (!site.schemaReady()) return;
            for (String id : assets.garbageCandidates()) {
                var asset = assets.selectById(id);
                // 再次按最新引用条件删除登记并提交，再清存储；过期扫描绝不能撤销刚完成的绑定。
                if (assets.removeGarbage(id) != 1) continue;
                if (asset != null && !MediaStorageService.LOCAL.equals(asset.storageType())) {
                    purgeRemote(asset);
                } else {
                    store.remove(id);
                }
            }
            String shard = Integer.toHexString(bucket++ & 15);
            // 崩溃遗留的未登记文件超过宽限期才查删，不碰其他目录或注册中资源。
            var oldestLive = Instant.now().minus(1, ChronoUnit.HOURS);
            store.reapOrphans(shard, new HashSet<>(assets.registeredInBucket(shard)), oldestLive);
        } catch (IOException | RuntimeException failure) {
            log.warn("暂未能回收孤立媒体资源（{}）。", failure.getClass().getSimpleName());
        }
    }

    /**
     * 远端删除在删行之后进行：行已删即无人可读，即便远端删除失败也只遗留孤儿对象，
     * 由管理员在图床侧处理，不冒「删了对象却留下引用」的风险。
     */
    private void purgeRemote(MediaAssetMapper.Asset asset) {
        try {
            if (!storage.deleteRemote(asset.storageType(), asset.remoteUrl())) {
                log.info("图床 {} 不支持删除，远端文件保留（{}）。", asset.storageType(), asset.id());
            }
        } catch (RuntimeException failure) {
            log.warn("远端图片清理未完成，请检查图床后手动处理（{}）。", asset.id());
        }
    }
}
