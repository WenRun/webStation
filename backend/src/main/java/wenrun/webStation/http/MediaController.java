package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.media.MediaAssetService;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class MediaController {
    private final MediaAssetService media;

    /** 绑定只接受受控栅格图片的私有媒体服务。 */
    MediaController(MediaAssetService media) { this.media = media; }

    /** 登录并通过 CSRF 后上传原始图片，成功仅创建本人可读的暂存资源，不改变头像等已保存设置。 */
    @PostMapping(value = "/api/me/uploads", consumes = {"image/png", "image/jpeg", "image/webp", MediaType.APPLICATION_OCTET_STREAM_VALUE})
    ResponseEntity<MediaAssetService.Upload> upload(@AuthenticationPrincipal SessionIdentity identity, @RequestParam String purpose,
                                                   HttpServletRequest request) throws IOException {
        MediaType declared = MediaType.parseMediaType(request.getContentType());
        var result = media.upload(identity, purpose, (declared.getType() + "/" + declared.getSubtype()).toLowerCase(Locale.ROOT),
                request.getContentLengthLong(), request.getInputStream());
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    /** 在一个受限请求中校验整批背景；任一张不合规时不创建暂存。 */
    @PostMapping(value = "/api/me/uploads/backgrounds", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    ResponseEntity<List<MediaAssetService.Upload>> backgrounds(@AuthenticationPrincipal SessionIdentity identity,
                                                               HttpServletRequest request) throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED).body(media.uploadBackgrounds(identity, request.getContentLengthLong(), request.getInputStream()));
    }

    /** 读取同工作区有效暂存或当前仍关联的图片；背景可选移动端大小。 */
    @GetMapping("/api/assets/{id}")
    ResponseEntity<byte[]> privateImage(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String id,
                                        @RequestParam(required = false) String variant) {
        return image(media.readPrivate(identity, id, variant));
    }

    /** 仅返回默认外观或有效公开卡片仍引用的图片，绝不返回个人外观或头像。 */
    @GetMapping("/api/public/assets/{id}")
    ResponseEntity<byte[]> publicImage(@PathVariable String id, @RequestParam(required = false) String variant) {
        return image(media.readPublic(id, variant));
    }

    private static ResponseEntity<byte[]> image(MediaAssetService.Content image) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType())).body(image.bytes());
    }
}
