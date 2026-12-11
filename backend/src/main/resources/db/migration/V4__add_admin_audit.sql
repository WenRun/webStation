CREATE TABLE admin_audit (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '审计记录主键（UUID）',
    actor_user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '操作时的管理员账号 ID',
    actor_username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '操作时的管理员用户名',
    action VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '管理动作类型，不存请求内容',
    target_user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '被操作账号 ID，站点设置操作为空',
    outcome VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '操作结果：SUCCESS 或 FAILED',
    result_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '结果代码，不记录原始异常或凭据',
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '服务端生成的请求追踪号',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '操作时间',
    PRIMARY KEY (id),
    KEY idx_admin_audit_created_at (created_at, id),
    CONSTRAINT chk_admin_audit_outcome CHECK (outcome IN ('SUCCESS', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站点管理操作审计';
