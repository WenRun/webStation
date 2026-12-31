-- 目录键与实例 type 分离。仅迁移运营配置，不改变实例、布局、公开投影和备份格式。
ALTER TABLE plugin_catalog
    MODIFY type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '编译内置模板标识，独立款式为 type.style',
    ADD COLUMN sort_order INT NOT NULL DEFAULT 100 COMMENT '分类内按升序显示',
    ADD COLUMN recommended BOOLEAN NOT NULL DEFAULT FALSE COMMENT '分类内优先展示',
    ADD COLUMN default_config JSON NULL COMMENT '允许预设的非个人配置',
    ADD COLUMN default_appearance JSON NULL COMMENT '仅复制到新卡的外观',
    ADD CONSTRAINT chk_template_order CHECK (sort_order BETWEEN 0 AND 9999),
    ADD CONSTRAINT chk_template_recommended CHECK (recommended IN (0, 1));

-- 原大类的上下架、尺寸覆盖下传到全组；原默认款继承名称、说明，显式指定的默认款优先。
INSERT INTO plugin_catalog (id, type, listed, name_override, description_override, default_width, default_height, sort_order, revision)
SELECT UUID(), CONCAT(s.plugin, '.', s.style_id), p.listed,
       IF(s.style_id = COALESCE(CONVERT(p.default_style USING utf8mb4), IF(s.plugin='clock','digital','current')), p.name_override, NULL),
       IF(s.style_id = COALESCE(CONVERT(p.default_style USING utf8mb4), IF(s.plugin='clock','digital','current')), p.description_override, NULL),
       p.default_width, p.default_height, IF(s.style_id = CONVERT(p.default_style USING utf8mb4), 0, s.weight), p.revision
FROM plugin_catalog p JOIN (
    SELECT 'clock' AS plugin, 'analog' AS style_id, 10 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'digital' AS style_id, 20 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'world' AS style_id, 30 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'flip' AS style_id, 40 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'calendar' AS style_id, 50 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'aurora' AS style_id, 60 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'clear' AS style_id, 70 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'rings' AS style_id, 80 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'nixie' AS style_id, 90 AS weight
    UNION ALL SELECT 'clock' AS plugin, 'matrix' AS style_id, 100 AS weight
    UNION ALL SELECT 'weather' AS plugin, 'current' AS style_id, 10 AS weight
    UNION ALL SELECT 'weather' AS plugin, 'wide' AS style_id, 20 AS weight
    UNION ALL SELECT 'weather' AS plugin, 'hourly' AS style_id, 30 AS weight
    UNION ALL SELECT 'weather' AS plugin, 'weekly' AS style_id, 40 AS weight
    UNION ALL SELECT 'weather' AS plugin, 'air' AS style_id, 50 AS weight
    UNION ALL SELECT 'weather' AS plugin, 'sunset' AS style_id, 60 AS weight
    UNION ALL SELECT 'weather' AS plugin, 'alert' AS style_id, 70 AS weight
    UNION ALL SELECT 'weather' AS plugin, 'weeklist' AS style_id, 80 AS weight
) s ON s.plugin = CONVERT(p.type USING utf8mb4);

DELETE FROM plugin_catalog WHERE type IN ('clock', 'weather');
