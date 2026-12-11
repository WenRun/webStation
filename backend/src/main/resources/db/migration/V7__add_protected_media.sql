CREATE TABLE media_assets (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '随机 UUID 主键，服务端以此派生本地存储键',
    workspace_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '从当前会话确定的资源所属工作区 ID',
    purpose VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '资源用途：avatar 为本人头像，card_icon 为卡片图标',
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'STAGED 待绑定、BOUND 已绑定、RETIRED 已撤销',
    size_bytes INT UNSIGNED NOT NULL COMMENT '去除元数据并生成缩略图后的 PNG 字节数',
    width SMALLINT UNSIGNED NOT NULL COMMENT '缩略图像素宽度',
    height SMALLINT UNSIGNED NOT NULL COMMENT '缩略图像素高度',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '资源登记时间，用于孤立文件宽限期',
    expires_at TIMESTAMP(6) NULL COMMENT '待绑定过期或撤销清理时间，已绑定时为空',
    PRIMARY KEY (id),
    KEY idx_media_assets_workspace (workspace_id, state),
    KEY idx_media_assets_gc (expires_at, id),
    CONSTRAINT chk_media_purpose CHECK (purpose IN ('avatar', 'card_icon')),
    CONSTRAINT chk_media_state CHECK (state IN ('STAGED', 'BOUND', 'RETIRED')),
    CONSTRAINT chk_media_size CHECK (size_bytes BETWEEN 1 AND 131072 AND width BETWEEN 1 AND 160 AND height BETWEEN 1 AND 160)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本地受保护图片登记及暂存生命周期，不存原始文件名和内容';

ALTER TABLE user_profiles
    ADD COLUMN avatar_asset_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '当前使用的本人头像资源 ID，应用事务校验用途与所有者',
    ADD KEY idx_user_profiles_avatar (avatar_asset_id);

ALTER TABLE card_instances
    ADD COLUMN icon_asset_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '卡片图标资源 ID；后续图标表单写入，公开读取需核验当前卡片关系',
    ADD KEY idx_card_instances_icon (icon_asset_id);
