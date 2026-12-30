-- 图床存储配置：站点管理可配置 S3 兼容、WebDAV 或自建图床 API 存放新上传的图片；
-- 未配置（NULL 或 backend=none）时沿用本地文件系统。经本站 /api/assets/** 代理读取，
-- 不直接向访客下发外部地址。配置对象整体保留（切回本地也不清除旧连接信息），
-- 密钥明文存库但任何接口都不回显；更换后端后已有图片按各自 storage_type 继续读取。
ALTER TABLE site_settings
    ADD COLUMN media_storage JSON NULL COMMENT '图床存储配置对象：backend/s3/webdav/imagehost，NULL 或 backend=none 表示使用本地磁盘' AFTER registration_open,
    ADD CONSTRAINT chk_site_media_storage CHECK (JSON_TYPE(media_storage) = 'OBJECT' OR media_storage IS NULL);

-- 每张图片登记自己的存储位置：只新图入库，存量本地图片不改写，更换图床后旧图仍按原位置读取。
ALTER TABLE media_assets
    ADD COLUMN storage_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'local'
        COMMENT '存储位置：local 本地盘，s3/webdav/imagehost 为站点配置的外部图床',
    ADD COLUMN remote_url VARCHAR(2048) CHARACTER SET ascii COLLATE ascii_bin NULL
        COMMENT '外部存储定位符 JSON 数组：S3/WebDAV 为对象键、图床为返回 URL；主版本在前，背景移动版在后',
    ADD CONSTRAINT chk_media_storage_type CHECK (storage_type IN ('local', 's3', 'webdav', 'imagehost'));
