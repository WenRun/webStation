-- 和风凭据仅供站点服务端使用，默认未启用；备份含凭据须限制访问。
ALTER TABLE site_settings
    ADD COLUMN qweather_settings JSON NULL COMMENT '和风天气服务端配置，包含 API Host、凭据和站点请求限额' AFTER media_storage,
    ADD CONSTRAINT chk_qweather_settings CHECK (JSON_TYPE(qweather_settings) = 'OBJECT' OR qweather_settings IS NULL);
