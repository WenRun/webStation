package wenrun.webStation.media.storage;

/** 外部图床读写失败；调用方据此返回图片存储暂不可用，不向访客透出远端细节。 */
public class MediaStorageException extends RuntimeException {
    public MediaStorageException(String message) { super(message); }
    public MediaStorageException(String message, Throwable cause) { super(message, cause); }
}
