package wenrun.webStation.media;

import org.springframework.http.HttpStatus;
import wenrun.webStation.http.RequestFailure;

/** 不接受客户端指定缩略图规格、存储路径或访问权限。 */
enum MediaPurpose {
    AVATAR("avatar", 512 * 1024),
    CARD_ICON("card_icon", 256 * 1024),
    LOGO("logo", 512 * 1024),
    BACKGROUND("background", 2 * 1024 * 1024);

    final String code;
    final int maxInputBytes;

    MediaPurpose(String code, int maxInputBytes) {
        this.code = code;
        this.maxInputBytes = maxInputBytes;
    }

    static MediaPurpose require(String purpose) {
        for (var value : values()) if (value.code.equals(purpose)) return value;
        throw new RequestFailure(HttpStatus.BAD_REQUEST, "INVALID_MEDIA_PURPOSE", "不支持此图片用途。");
    }
}
