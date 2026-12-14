-- 内网入口设置已移除：内外网改为按访问地址和反向代理看到的访客地址自动判断，不再需要站点级来源列表。
ALTER TABLE site_settings DROP COLUMN lan_origins;
