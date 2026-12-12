CREATE TABLE plugin_catalog (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '组件目录记录主键（UUID）',
    type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '与随应用编译的组件类型对应',
    listed BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否允许新建，不影响现有实例',
    name_override VARCHAR(64) NULL COMMENT '组件名称覆盖，NULL 使用代码默认',
    description_override VARCHAR(200) NULL COMMENT '组件说明覆盖，NULL 使用代码默认',
    default_style VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '新建默认样式，NULL 使用代码默认',
    default_width TINYINT UNSIGNED NULL COMMENT '新建默认宽度，按 24 列网格计，NULL 使用代码默认',
    default_height SMALLINT UNSIGNED NULL COMMENT '新建默认高度，按网格行计，NULL 使用代码默认',
    revision BIGINT NOT NULL DEFAULT 0 COMMENT '目录修订号，用于避免管理员相互覆盖',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '最后一次目录修改时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_plugin_catalog_type (type),
    CONSTRAINT chk_plugin_catalog_listed CHECK (listed IN (0, 1)),
    CONSTRAINT chk_plugin_catalog_width CHECK (default_width BETWEEN 1 AND 24),
    CONSTRAINT chk_plugin_catalog_height CHECK (default_height BETWEEN 1 AND 2400)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='随应用发布的组件目录与管理员覆盖值，不保存或执行脚本';

-- 新类型随发布补种缺失项；已有项的默认值和上架状态不能被升级覆盖。
INSERT INTO plugin_catalog (id, type)
SELECT UUID(), 'link' WHERE NOT EXISTS (SELECT 1 FROM plugin_catalog WHERE type = 'link');

ALTER TABLE admin_audit
    ADD COLUMN target_plugin_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '操作对象的内置组件标识，不记录模板内容';
