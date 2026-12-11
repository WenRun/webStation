package wenrun.webStation.http;

import wenrun.webStation.site.PublicSiteService;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HealthController {
    private final PublicSiteService site;
    private final Path storageRoot;

    HealthController(PublicSiteService site, @Value("${webstation.storage.root}") String storageRoot) {
        this.site = site;
        this.storageRoot = Path.of(storageRoot);
    }

    @GetMapping("/livez")
    HealthStatus live() {
        return new HealthStatus("UP");
    }

    @GetMapping("/readyz")
    ResponseEntity<HealthStatus> ready() {
        try {
            if (Files.isDirectory(storageRoot) && Files.isReadable(storageRoot) && Files.isWritable(storageRoot)
                    && site.schemaReady()) {
                return ResponseEntity.ok(new HealthStatus("UP"));
            }
        } catch (DataAccessException ignored) {
            // 就绪检查不泄露数据库细节，也不依赖 Redis 等可选服务。
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new HealthStatus("DOWN"));
    }

    record HealthStatus(String status) {}
}
