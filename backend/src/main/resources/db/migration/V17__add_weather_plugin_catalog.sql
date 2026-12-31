-- 仅补充天气模板，不覆盖管理员已保存的目录设置。
INSERT INTO plugin_catalog (id, type)
SELECT UUID(), 'weather' WHERE NOT EXISTS (SELECT 1 FROM plugin_catalog WHERE type = 'weather');
