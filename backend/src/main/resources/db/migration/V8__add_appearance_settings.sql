ALTER TABLE site_appearance
    ADD COLUMN logo_asset_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '站点默认 Logo 的媒体引用，NULL 使用内置 Logo',
    ADD COLUMN options JSON NOT NULL DEFAULT (JSON_OBJECT()) COMMENT '默认备案、导航显示开关和图库模式',
    ADD COLUMN revision BIGINT NOT NULL DEFAULT 0 COMMENT '站点外观乐观修订号，不影响卡片布局';

CREATE TABLE workspace_appearance (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '个人外观设置主键（UUID）',
    workspace_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '所属工作区 ID，由当前会话确定',
    display_name VARCHAR(64) NULL COMMENT '个人站名，NULL 继承站点默认',
    logo_asset_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '个人 Logo 资源，NULL 继承站点默认',
    options JSON NOT NULL COMMENT '个人备案、导航显示开关和图库模式，空值继承',
    revision BIGINT NOT NULL COMMENT '个人外观乐观修订号，不影响卡片布局',
    PRIMARY KEY (id),
    UNIQUE KEY uk_workspace_appearance_scope (workspace_id),
    KEY idx_workspace_appearance_logo (logo_asset_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个人站点外观覆盖，不复制站点默认配置';

CREATE TABLE appearance_gallery (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '图库条目主键（UUID）',
    scope_key VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '固定 site 表示默认图库，否则为所属工作区 UUID',
    asset_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '已绑定背景资源 ID，保存时校验归属与用途',
    ordinal INT NOT NULL COMMENT '从零开始的图库排序',
    PRIMARY KEY (id),
    UNIQUE KEY uk_appearance_gallery_position (scope_key, ordinal),
    UNIQUE KEY uk_appearance_gallery_asset (scope_key, asset_id),
    KEY idx_appearance_gallery_asset (asset_id),
    CONSTRAINT chk_appearance_gallery_ordinal CHECK (ordinal BETWEEN 0 AND 7)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站点默认或个人工作区的有序背景图库';

ALTER TABLE media_assets
    DROP CHECK chk_media_purpose,
    DROP CHECK chk_media_size,
    ADD COLUMN mobile_size_bytes INT UNSIGNED NULL COMMENT '背景移动端 JPEG 字节数，普通缩略图不创建此版本',
    MODIFY COLUMN purpose VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '资源用途：本人头像、卡片图标、站点 Logo 或背景',
    MODIFY COLUMN size_bytes INT UNSIGNED NOT NULL COMMENT '重编码后的主图片字节数（背景为桌面 JPEG，其余为 PNG）',
    MODIFY COLUMN width SMALLINT UNSIGNED NOT NULL COMMENT '主图片像素宽度',
    MODIFY COLUMN height SMALLINT UNSIGNED NOT NULL COMMENT '主图片像素高度',
    ADD CONSTRAINT chk_media_purpose_v8 CHECK (purpose IN ('avatar', 'card_icon', 'logo', 'background')),
    ADD CONSTRAINT chk_media_size_v8 CHECK (
        (purpose = 'background' AND size_bytes BETWEEN 1 AND 393216 AND mobile_size_bytes IS NOT NULL
            AND mobile_size_bytes BETWEEN 1 AND 196608 AND width BETWEEN 1 AND 1600 AND height BETWEEN 1 AND 1600)
        OR (purpose <> 'background' AND mobile_size_bytes IS NULL AND size_bytes BETWEEN 1 AND 131072
            AND width BETWEEN 1 AND 160 AND height BETWEEN 1 AND 160)
    );
