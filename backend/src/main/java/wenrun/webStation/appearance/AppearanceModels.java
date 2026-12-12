package wenrun.webStation.appearance;

import java.util.List;
import wenrun.webStation.account.SessionIdentity;

public final class AppearanceModels {
    private AppearanceModels() {}

    public record Filing(String label, String url) {}
    public record Visibility(Boolean logo, Boolean name, Boolean filings) {}
    public record Options(Filing icp, Filing police, Visibility visibility, String mode, Integer intervalSeconds,
                          String fixedAssetId) {}
    public record Config(String name, String logoAssetId, Filing icp, Filing police, Visibility visibility,
                         String mode, Integer intervalSeconds, String fixedAssetId, List<String> imageIds) {
        Options options() { return new Options(icp, police, visibility, mode, intervalSeconds, fixedAssetId); }
    }
    public record Edit(long baseRevision, Config config) {}
    public record Editor(String scope, long revision, Config config, View defaults, View effective,
                         SessionIdentity.Viewer viewer) {}
    public record Image(String id, String url, String mobileUrl) {}
    public record Background(String mode, List<Image> images, int intervalSeconds, String fixedAssetId) {}
    public record View(String name, String logoUrl, Visibility visibility, List<Filing> filings, Background background) {}
}
