package wenrun.webStation.appearance;

import static wenrun.webStation.appearance.AppearanceModels.*;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import wenrun.webStation.http.RequestFailure;
import wenrun.webStation.media.MediaAssetService;
import wenrun.webStation.media.MediaPaths;

final class AppearanceRules {
    private static final Set<String> MODES = Set.of("random", "rotation", "fixed");
    private static final Visibility VISIBLE = new Visibility(true, true, true);

    private AppearanceRules() {}

    static Config normalize(Config input, boolean defaults) {
        String name = text(input.name(), 64, "站名不能超过 64 个字符且不能包含控制字符。");
        if (defaults && name == null) name = "webStation";
        String logo = assetId(input.logoAssetId());
        var visibility = visibility(input.visibility(), defaults ? VISIBLE : new Visibility(null, null, null));
        String mode = input.mode() == null ? "fixed" : input.mode();
        int interval = input.intervalSeconds() == null ? 15 : input.intervalSeconds();
        if (!MODES.contains(mode) || interval < 5 || interval > 120) throw invalid("背景模式无效，轮播间隔须为 5 至 120 秒。");
        var images = input.imageIds() == null ? List.<String>of() : input.imageIds();
        if (images.size() > MediaAssetService.GALLERY_LIMIT || new LinkedHashSet<>(images).size() != images.size()
                || images.stream().anyMatch(id -> !MediaPaths.validId(id))) {
            throw invalid("图库最多包含 8 张不同的有效资源。");
        }
        // 删除固定图片时重新选择同一图库首张；图库为空时解析层决定继承或内置。
        String fixed = images.isEmpty() ? null : input.fixedAssetId() != null && images.contains(input.fixedAssetId())
                ? input.fixedAssetId() : images.getFirst();
        return new Config(name, logo, filing(input.icp()), filing(input.police()), visibility,
                mode, interval, fixed, List.copyOf(images));
    }

    static View resolve(Config defaults, Config personal) {
        Config own = personal == null ? normalize(new Config(null, null, null, null, null, null, null, null, List.of()), false) : personal;
        String name = own.name() == null ? defaults.name() : own.name();
        String logo = own.logoAssetId() == null ? publicUrl(defaults.logoAssetId()) : MediaPaths.privateUrl(own.logoAssetId());
        var flags = visibility(own.visibility(), defaults.visibility());
        // 备案号码和链接是同一个继承单元；个人只填号码时不借用站点链接。
        var icp = own.icp() == null ? defaults.icp() : own.icp();
        var police = own.police() == null ? defaults.police() : own.police();
        var filings = new java.util.ArrayList<Filing>(2);
        if (icp != null) filings.add(icp);
        if (police != null) filings.add(police);
        boolean overrideGallery = !own.imageIds().isEmpty();
        var gallery = overrideGallery ? own : defaults;
        var images = gallery.imageIds().stream().map(id -> {
            String url = overrideGallery ? MediaPaths.privateUrl(id) : publicUrl(id);
            return new Image(id, url, url + "?variant=mobile");
        }).toList();
        var background = new Background(images.isEmpty() ? "builtin" : gallery.mode(), images, gallery.intervalSeconds(), gallery.fixedAssetId());
        return new View(name, logo, flags, List.copyOf(filings), background);
    }

    static String publicUrl(String id) { return MediaPaths.validId(id) ? "/api/public/assets/" + id : null; }

    private static Visibility visibility(Visibility take, Visibility fallback) {
        if (take == null) return fallback;
        return new Visibility(take.logo() == null ? fallback.logo() : take.logo(),
                take.name() == null ? fallback.name() : take.name(),
                take.filings() == null ? fallback.filings() : take.filings());
    }

    private static String assetId(String id) {
        if (id != null && !MediaPaths.validId(id)) throw invalid("图片标识无效。");
        return id;
    }

    private static Filing filing(Filing input) {
        if (input == null) return null;
        String label = text(input.label(), 64, "备案号码不能超过 64 个字符且不能包含控制字符。");
        return label == null ? null : new Filing(label, filingLink(input.url()));
    }

    private static String filingLink(String input) {
        String link = text(input, 2048, "备案链接不能超过 2048 个字符且不能包含控制字符。");
        if (link == null) return null;
        try {
            URI uri = new URI(link);
            if (("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getRawUserInfo() == null && uri.getPort() <= 65535
                    && !uri.getRawAuthority().endsWith(":")) return link;
        } catch (URISyntaxException ignored) {
            // 不向客户端暴露解析异常或原始内容。
        }
        throw invalid("备案链接必须是无帐号凭据的 HTTP(S) 地址。");
    }

    private static String text(String input, int max, String message) {
        if (input == null || input.isBlank()) return null;
        String trimmed = input.strip();
        if (trimmed.codePointCount(0, trimmed.length()) > max || trimmed.codePoints().anyMatch(value -> Character.isISOControl(value)
                || value >= Character.MIN_SURROGATE && value <= Character.MAX_SURROGATE)) throw invalid(message);
        return trimmed;
    }

    private static RequestFailure invalid(String message) {
        return new RequestFailure(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_APPEARANCE", message);
    }
}
