CREATE TABLE layout_items (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '布局位置记录主键（UUID）',
    workspace_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '所属工作区 ID，由应用校验归属',
    card_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '同工作区的卡片实例 ID',
    x TINYINT UNSIGNED NOT NULL COMMENT '桌面画布起始列，从 0 开始',
    y SMALLINT UNSIGNED NOT NULL COMMENT '桌面画布起始行，从 0 开始',
    w TINYINT UNSIGNED NOT NULL COMMENT '卡片所占的整数列数',
    h SMALLINT UNSIGNED NOT NULL COMMENT '卡片所占的整数行数',
    PRIMARY KEY (id),
    UNIQUE KEY uk_layout_workspace_card (workspace_id, card_id),
    KEY idx_layout_workspace_order (workspace_id, y, x, card_id),
    CONSTRAINT chk_layout_columns CHECK (w > 0 AND x + w <= 24),
    CONSTRAINT chk_layout_rows CHECK (h > 0 AND y + h <= 2400)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个人工作区已保存的 24 列布局位置，不存编辑草稿';
