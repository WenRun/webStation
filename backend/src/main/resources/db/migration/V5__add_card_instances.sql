CREATE TABLE card_instances (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '卡片实例主键（UUID）',
    workspace_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '所属工作区 ID，由应用校验归属',
    type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '内置插件的稳定类型标识',
    config_version INT UNSIGNED NOT NULL COMMENT '实例使用的插件配置结构版本',
    title VARCHAR(64) NOT NULL COMMENT '卡片名称',
    style VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '卡片样式标识',
    is_public BOOLEAN NOT NULL DEFAULT FALSE COMMENT '是否允许对访客公开，当前阶段始终为私有',
    config JSON NOT NULL COMMENT '由对应插件规范化后的私有配置',
    data_bytes INT UNSIGNED NOT NULL COMMENT '规范化实例 JSON 的 UTF-8 字节数，用于工作区配额',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间，用于列表排序',
    PRIMARY KEY (id),
    KEY idx_cards_workspace_created (workspace_id, created_at, id),
    KEY idx_cards_workspace_type_created (workspace_id, type, created_at, id),
    CONSTRAINT chk_card_config_object CHECK (JSON_TYPE(config) = 'OBJECT'),
    CONSTRAINT chk_card_public_flag CHECK (is_public IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个人卡片实例，与首页布局位置分开保存';
