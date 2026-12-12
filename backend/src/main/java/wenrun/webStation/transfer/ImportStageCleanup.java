package wenrun.webStation.transfer;

import java.io.IOException;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import wenrun.webStation.site.PublicSiteService;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ImportStageCleanup {
    private static final Logger log = LoggerFactory.getLogger(ImportStageCleanup.class);
    private final ImportJobMapper jobs;
    private final ImportStageStore store;
    private final PublicSiteService site;

    ImportStageCleanup(ImportJobMapper jobs, ImportStageStore store, PublicSiteService site) {
        this.jobs = jobs;
        this.store = store;
        this.site = site;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
    public void sweep() {
        try {
            if (!site.schemaReady()) return;
            for (String id : jobs.expiredIds()) {
                // 重新检查有效期，不能删除已提交且刷新保留期的结果。
                if (jobs.deleteExpired(id) == 1) store.remove(id);
            }
            store.sweep(jobs.stagedIds(), Instant.now().minusSeconds(3600));
        } catch (IOException | RuntimeException failure) {
            log.warn("暂未能回收过期备份暂存（{}）。", failure.getClass().getSimpleName());
        }
    }
}
