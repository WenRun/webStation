CREATE TABLE user_profiles (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '个人资料主键（UUID）',
    user_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '账号 ID，每个账号最多一份资料',
    email VARCHAR(254) NULL COMMENT '本人可选邮箱，不验证归属，不作为登录或找回凭据',
    phone VARCHAR(32) NULL COMMENT '本人可选手机号码，可包含国家或地区代码',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_profiles_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='账号私有资料';
