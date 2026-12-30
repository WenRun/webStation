package wenrun.webStation.media.storage;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import wenrun.webStation.http.RequestFailure;

/**
 * 图床配置的形状定义、校验与序列化。配置对象存于 site_settings.media_storage（JSON），
 * 顶层与每个分节都只接受白名单字段；密钥字段（s3.secretKey、webdav.password、imagehost.token）
 * 留空表示沿用已存值，任何对外视图都不回显密钥明文，只给 xxxSet 布尔值。
 */
public final class MediaStorageTypes {
    public static final String NONE = "none";
    public static final String S3 = "s3";
    public static final String WEBDAV = "webdav";
    public static final String IMAGEHOST = "imagehost";
    /** 出站统一秒级超时：远端缓慢时快速失败，不拖住上传线程或站点锁。 */
    public static final int CONNECT_TIMEOUT_SECONDS = 3;
    public static final int READ_TIMEOUT_SECONDS = 8;

    private MediaStorageTypes() {}

    public record Config(String backend, S3 s3, WebDav webdav, ImageHost imagehost) {
        public static Config empty() { return new Config(NONE, null, null, null); }
        boolean configured() { return !NONE.equals(backend); }
    }

    /** 密钥字段 secretKey 可能保留空串（表示未配置），只有激活后端才要求非空。 */
    public record S3(String endpoint, String region, String bucket, String accessKey, String secretKey, boolean pathStyle) {}

    public record WebDav(String baseUrl, String username, String password) {}

    public record ImageHost(String uploadUrl, String fileField, String tokenHeader, String token, String urlField) {}

    /** 提交的 JSON 必须整体通过白名单与形状校验；密钥允许为空串或缺失，待与已存配置合并。 */
    public static Config parse(JsonNode node) {
        if (node == null || !node.isObject()) throw invalid();
        onlyKeys(node, "backend", "s3", "webdav", "imagehost");
        String backend = text(node, "backend", null);
        if (!List.of(NONE, S3, WEBDAV, IMAGEHOST).contains(backend)) throw invalid();
        S3 s3 = node.has("s3") ? parseS3(section(node, "s3")) : null;
        WebDav webdav = node.has("webdav") ? parseWebDav(section(node, "webdav")) : null;
        ImageHost imagehost = node.has("imagehost") ? parseImageHost(section(node, "imagehost")) : null;
        return new Config(backend, s3, webdav, imagehost);
    }

    /** 空密钥沿用旧值；提交里缺掉的整个分节按删除处理（前端总是提交完整表单）。 */
    public static Config merge(Config old, Config submitted) {
        return new Config(submitted.backend(),
                submitted.s3() == null ? null : mergeS3(old.s3(), submitted.s3()),
                submitted.webdav() == null ? null : mergeWebDav(old.webdav(), submitted.webdav()),
                submitted.imagehost() == null ? null : mergeImageHost(old.imagehost(), submitted.imagehost()));
    }

    /** 激活的后端必须配置完整：连接字段齐全、密钥非空；未激活分节只做形状约束。 */
    public static void validate(Config config) {
        switch (config.backend()) {
            case S3 -> {
                if (config.s3() == null || config.s3().accessKey().isBlank() || config.s3().secretKey().isBlank()) throw invalid();
            }
            case WEBDAV -> {
                if (config.webdav() == null) throw invalid();
            }
            case IMAGEHOST -> {
                if (config.imagehost() == null || config.imagehost().token().isBlank()) throw invalid();
            }
            default -> { }
        }
    }

    /** 存库视图：完整配置对象，含密钥明文；只写数据库，绝不直接作为接口响应。 */
    public static ObjectNode storedJson(Config config) {
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.put("backend", config.backend());
        if (config.s3() != null) {
            var s3 = root.putObject("s3");
            s3.put("endpoint", config.s3().endpoint()).put("region", config.s3().region()).put("bucket", config.s3().bucket())
                    .put("accessKey", config.s3().accessKey()).put("secretKey", config.s3().secretKey())
                    .put("pathStyle", config.s3().pathStyle());
        }
        if (config.webdav() != null) {
            var webdav = root.putObject("webdav");
            webdav.put("baseUrl", config.webdav().baseUrl()).put("username", config.webdav().username())
                    .put("password", config.webdav().password());
        }
        if (config.imagehost() != null) {
            var imagehost = root.putObject("imagehost");
            imagehost.put("uploadUrl", config.imagehost().uploadUrl()).put("fileField", config.imagehost().fileField())
                    .put("tokenHeader", config.imagehost().tokenHeader()).put("token", config.imagehost().token())
                    .put("urlField", config.imagehost().urlField());
        }
        return root;
    }

    /** 接口视图：密钥替换为 xxxSet 布尔值，其余字段原样回显给管理页。 */
    public static ObjectNode maskedJson(Config config) {
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.put("backend", config.backend());
        if (config.s3() != null) {
            var s3 = root.putObject("s3");
            s3.put("endpoint", config.s3().endpoint()).put("region", config.s3().region()).put("bucket", config.s3().bucket())
                    .put("accessKey", config.s3().accessKey()).put("pathStyle", config.s3().pathStyle())
                    .put("secretKeySet", !config.s3().secretKey().isBlank());
        }
        if (config.webdav() != null) {
            var webdav = root.putObject("webdav");
            webdav.put("baseUrl", config.webdav().baseUrl()).put("username", config.webdav().username())
                    .put("passwordSet", !config.webdav().password().isBlank());
        }
        if (config.imagehost() != null) {
            var imagehost = root.putObject("imagehost");
            imagehost.put("uploadUrl", config.imagehost().uploadUrl()).put("fileField", config.imagehost().fileField())
                    .put("tokenHeader", config.imagehost().tokenHeader()).put("urlField", config.imagehost().urlField())
                    .put("tokenSet", !config.imagehost().token().isBlank());
        }
        return root;
    }

    /** 定位符以 JSON 数组落库：主版本在前，背景移动版在后。 */
    public static String writeLocators(Iterable<String> locators) {
        ArrayNode array = JsonNodeFactory.instance.arrayNode();
        locators.forEach(array::add);
        return array.toString();
    }

    private static S3 parseS3(JsonNode section) {
        onlyKeys(section, "endpoint", "region", "bucket", "accessKey", "secretKey", "pathStyle");
        String region = text(section, "region", "");
        if (region.isBlank()) region = "us-east-1";
        else if (!region.matches("^[A-Za-z0-9-]{1,64}$")) throw invalid();
        return new S3(url(section, "endpoint"), region,
                pattern(section, "bucket", "^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$"),
                text(section, "accessKey", ""), secret(section, "secretKey"),
                section.has("pathStyle") && section.path("pathStyle").isBoolean() ? section.path("pathStyle").asBoolean() : true);
    }

    private static WebDav parseWebDav(JsonNode section) {
        onlyKeys(section, "baseUrl", "username", "password");
        return new WebDav(url(section, "baseUrl"), text(section, "username", ""), secret(section, "password"));
    }

    private static ImageHost parseImageHost(JsonNode section) {
        onlyKeys(section, "uploadUrl", "fileField", "tokenHeader", "token", "urlField");
        String fileField = text(section, "fileField", "file");
        if (!fileField.matches("^[A-Za-z0-9_]{1,64}$")) throw invalid();
        String tokenHeader = text(section, "tokenHeader", "Authorization");
        if (!tokenHeader.matches("^[A-Za-z0-9-]{1,64}$")) throw invalid();
        return new ImageHost(url(section, "uploadUrl"), fileField, tokenHeader, secret(section, "token"),
                pattern(section, "urlField", "^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+){0,9}$"));
    }

    private static S3 mergeS3(S3 old, S3 next) {
        String secret = next.secretKey().isBlank() && old != null ? old.secretKey() : next.secretKey();
        return new S3(next.endpoint(), next.region(), next.bucket(), next.accessKey(), secret, next.pathStyle());
    }

    private static WebDav mergeWebDav(WebDav old, WebDav next) {
        String password = next.password().isBlank() && old != null ? old.password() : next.password();
        return new WebDav(next.baseUrl(), next.username(), password);
    }

    private static ImageHost mergeImageHost(ImageHost old, ImageHost next) {
        String token = next.token().isBlank() && old != null ? old.token() : next.token();
        return new ImageHost(next.uploadUrl(), next.fileField(), next.tokenHeader(), token, next.urlField());
    }

    /** 校验后端类型；URL 同时限制长度并拒绝控制字符混入。 */
    private static String url(JsonNode section, String key) {
        String value = text(section, key, null);
        if (value.length() > 512) throw invalid();
        try {
            URI uri = URI.create(value);
            if (uri.getHost() == null || !"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme())) throw invalid();
        } catch (IllegalArgumentException malformed) {
            throw invalid();
        }
        return value;
    }

    private static String text(JsonNode section, String key, String fallback) {
        JsonNode value = section.path(key);
        if (value.isMissingNode() || value.isNull()) {
            if (fallback == null) throw invalid();
            return fallback;
        }
        if (!value.isString()) throw invalid();
        String text = value.stringValue();
        if (text.length() > 256) throw invalid();
        return text;
    }

    /** 密钥类字段：缺失或 null 视为空串（沿用旧值），出现时必须是不含空白字符的短字符串。 */
    private static String secret(JsonNode section, String key) {
        JsonNode value = section.path(key);
        if (value.isMissingNode() || value.isNull()) return "";
        if (!value.isString() || value.stringValue().length() > 1024) throw invalid();
        return value.stringValue();
    }

    private static String pattern(JsonNode section, String key, String pattern) {
        String value = text(section, key, null);
        if (!value.matches(pattern)) throw invalid();
        return value;
    }

    private static JsonNode section(JsonNode node, String key) {
        JsonNode section = node.get(key);
        if (!section.isObject()) throw invalid();
        return section;
    }

    /** 与 JsonRequest.onlyFields 同一白名单纪律，这里独立实现以保持包边界。 */
    private static void onlyKeys(JsonNode node, String... allowed) {
        int recognized = 0;
        for (String key : allowed) if (node.has(key)) recognized++;
        if (recognized != node.size()) throw invalid();
    }

    public static RequestFailure invalid() {
        return new RequestFailure(HttpStatus.BAD_REQUEST, "MEDIA_STORAGE_INVALID", "图床配置不完整或格式不正确。");
    }
}
