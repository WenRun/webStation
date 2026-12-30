-- 访客页是站点资产，账号查询仍只按 owner_user_id 命中各自的个人工作区。
ALTER TABLE workspaces
    COMMENT = '个人工作区与站点独立访客工作区',
    MODIFY COLUMN owner_user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '个人工作区所属账号，站点访客工作区为空';

-- 升级从空白页开始，不把任何个人内容、媒体或旧公开许可复制到站点。
SET @guest_workspace = UUID();
INSERT INTO workspaces (id, owner_user_id) VALUES (@guest_workspace, NULL);
UPDATE site_settings SET publishing_workspace_id = @guest_workspace WHERE id = 1;
UPDATE card_instances SET is_public = FALSE WHERE is_public = TRUE;
