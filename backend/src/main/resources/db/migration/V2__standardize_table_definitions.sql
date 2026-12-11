-- 保留已发布的 V1；通过新迁移补齐注释并删除数据库外键，不重建业务数据。
ALTER TABLE users
    COMMENT = '用户账号',
    MODIFY COLUMN id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '账号主键（UUID）',
    MODIFY COLUMN username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '对外显示的用户名，保留大小写',
    MODIFY COLUMN username_key VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '小写用户名，用于登录查询和唯一性校验',
    MODIFY COLUMN password_hash VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '密码哈希，不保存明文口令',
    MODIFY COLUMN role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '角色：MEMBER 普通用户，ADMIN 管理员',
    MODIFY COLUMN status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '状态：ACTIVE 启用，DISABLED 停用',
    MODIFY COLUMN session_epoch BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '会话版本，用于使该账号的旧会话失效',
    MODIFY COLUMN created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '账号创建时间';

ALTER TABLE workspaces
    DROP FOREIGN KEY fk_workspaces_owner,
    COMMENT = '用户工作区，每个账号最多一个',
    MODIFY COLUMN id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '工作区主键（UUID）',
    MODIFY COLUMN owner_user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '工作区所属账号 ID，由应用校验',
    MODIFY COLUMN revision BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '工作区修订号，用于检测并发写入冲突';

ALTER TABLE site_settings
    DROP FOREIGN KEY fk_site_settings_publishing_workspace,
    RENAME INDEX fk_site_settings_publishing_workspace TO idx_site_settings_publishing_workspace,
    COMMENT = '全站业务设置，固定一条记录',
    MODIFY COLUMN id TINYINT UNSIGNED NOT NULL COMMENT '单例主键，固定为 1',
    MODIFY COLUMN registration_open BOOLEAN NOT NULL DEFAULT TRUE COMMENT '正式注册功能的开放开关',
    MODIFY COLUMN lan_origins JSON NOT NULL COMMENT '允许识别为内网的来源列表（JSON）',
    MODIFY COLUMN publishing_workspace_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '访客展示来源的工作区 ID，未设置时为空';

ALTER TABLE site_appearance
    COMMENT = '站点默认外观，固定一条记录',
    MODIFY COLUMN id TINYINT UNSIGNED NOT NULL COMMENT '单例主键，固定为 1',
    MODIFY COLUMN display_name VARCHAR(64) NOT NULL COMMENT '对外显示的站点名称';

-- 保留 Spring Session JDBC 使用的关联列和唯一性；实体主键统一为 id。
-- 先移除属性表的外键，再调整会话表的主键，应用负责删除关联属性。
ALTER TABLE SPRING_SESSION_ATTRIBUTES
    DROP FOREIGN KEY SPRING_SESSION_ATTRIBUTES_FK,
    DROP PRIMARY KEY,
    ADD COLUMN id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '会话属性主键（自增）' FIRST,
    ADD PRIMARY KEY (id),
    ADD UNIQUE KEY uk_spring_session_attribute (SESSION_PRIMARY_ID, ATTRIBUTE_NAME),
    COMMENT = 'Spring Session JDBC 会话属性',
    MODIFY COLUMN SESSION_PRIMARY_ID CHAR(36) NOT NULL COMMENT '关联会话的内部标识，对应 SPRING_SESSION.PRIMARY_ID',
    MODIFY COLUMN ATTRIBUTE_NAME VARCHAR(200) NOT NULL COMMENT '会话属性名称',
    MODIFY COLUMN ATTRIBUTE_BYTES BLOB NOT NULL COMMENT '序列化后的会话属性值';

ALTER TABLE SPRING_SESSION
    DROP PRIMARY KEY,
    ADD COLUMN id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '会话记录主键（自增）' FIRST,
    ADD PRIMARY KEY (id),
    ADD UNIQUE KEY uk_spring_session_primary_id (PRIMARY_ID),
    COMMENT = 'Spring Session JDBC 会话记录',
    MODIFY COLUMN PRIMARY_ID CHAR(36) NOT NULL COMMENT '框架内部唯一标识，用于关联会话属性',
    MODIFY COLUMN SESSION_ID CHAR(36) NOT NULL COMMENT '客户端会话标识，支持轮换',
    MODIFY COLUMN CREATION_TIME BIGINT NOT NULL COMMENT '会话创建时间（Unix 毫秒）',
    MODIFY COLUMN LAST_ACCESS_TIME BIGINT NOT NULL COMMENT '最后访问时间（Unix 毫秒）',
    MODIFY COLUMN MAX_INACTIVE_INTERVAL INT NOT NULL COMMENT '最大空闲时间（秒），负值表示不过期',
    MODIFY COLUMN EXPIRY_TIME BIGINT NOT NULL COMMENT '框架用于过期清理的时间（Unix 毫秒）',
    MODIFY COLUMN PRINCIPAL_NAME VARCHAR(100) NULL COMMENT '登录主体名称，用于按用户查找会话';
