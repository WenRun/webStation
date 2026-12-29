-- 搜索框组件随本版交付；仅补种缺失目录行，不覆盖管理员已保存的名称、默认值或上下架状态。
INSERT INTO plugin_catalog (id, type)
SELECT UUID(), 'search' WHERE NOT EXISTS (SELECT 1 FROM plugin_catalog WHERE type = 'search');
