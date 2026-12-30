package wenrun.webStation.media.storage;

/**
 * 外部图床的统一读写边界：上传一个版本返回「定位符」（S3/WebDAV 为对象键，自建图床为返回的公网 URL），
 * 之后读取与删除都按定位符进行。实现必须秒级超时、不重试、不吞异常，失败抛 {@link MediaStorageException}；
 * 定位符不存在时读取返回 null，由调用方按 404 处理。
 */
public interface MediaStorage {
    /** 后端类型代码，与 media_assets.storage_type 对应。 */
    String type();

    /** 是否支持按定位符删除；自建图床普遍没有删除接口，不支持时回收只清登记并保留远端文件。 */
    default boolean canDelete() { return true; }

    /**
     * 上传一个版本。key 是服务端按资源 ID 派生的对象键（与本地盘同名结构），
     * S3/WebDAV 直接采用，图床仅作为回显参考；返回实际取回定位符。
     */
    String put(String key, String contentType, byte[] bytes);

    /** 按定位符取回字节；定位符指向的对象不存在时返回 null。 */
    byte[] get(String locator);

    /** 按定位符删除；对象本就不存在时按成功处理。 */
    void delete(String locator);
}
