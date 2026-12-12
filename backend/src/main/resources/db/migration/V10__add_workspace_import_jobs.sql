CREATE TABLE import_jobs (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '不可预测的预检单主键（UUID），也是暂存文件名来源',
    workspace_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '会话确定的恢复目标工作区 ID',
    actor_user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '发起预检的账号 ID',
    base_revision BIGINT NOT NULL COMMENT '预检时目标工作区修订号',
    payload_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '已校验暂存文档的 SHA-256 摘要',
    size_bytes INT UNSIGNED NOT NULL COMMENT '规范化暂存文档字节数，提交成功后为零',
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'PREVIEWED 待确认或 COMMITTED 已恢复',
    result_revision BIGINT NULL COMMENT '恢复成功后的修订号，用于幂等重试',
    card_count INT UNSIGNED NOT NULL COMMENT '将恢复的卡片数（含未放置）',
    placed_count INT UNSIGNED NOT NULL COMMENT '将恢复的网格位置数',
    icon_count INT UNSIGNED NOT NULL COMMENT '将重新登记的去重图标数',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '预检单创建时间',
    expires_at TIMESTAMP(6) NOT NULL COMMENT '预检有效期或成功结果保留截止时间',
    PRIMARY KEY (id),
    KEY idx_import_jobs_owner (workspace_id, actor_user_id, state),
    KEY idx_import_jobs_expires (expires_at, id),
    CONSTRAINT chk_import_jobs_state CHECK (state IN ('PREVIEWED', 'COMMITTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='本人导航配置恢复预检与幂等结果，不存原文件名或配置正文';
