package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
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

    /** 私有图片送回已重编码的 PNG，按当前会话和绑定状态重新鉴权，不走静态目录。 */
    @GetMapping("/api/assets/{id}")
    ResponseEntity<byte[]> privateImage(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String id) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(media.readPrivate(identity, id));
    }

    /** 访客只能读取当前仍被有效公开卡片引用的图片，不能读取头像或未绑定资源。 */
    @GetMapping("/api/public/assets/{id}")
    ResponseEntity<byte[]> publicImage(@PathVariable String id) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(media.readPublic(id));
    }
}
