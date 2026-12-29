-- 卡片外观定制：本人视觉设置（透明度、内容缩放、边框、背景色、内边距档位），
-- 仅在本人首页与画布生效，不投影访客；NULL 或空对象表示全部跟随平台样式。
ALTER TABLE card_instances
    ADD COLUMN appearance JSON NULL COMMENT '本人定制外观：opacity/fontScale/padding/background/border，缺省键跟随平台样式' AFTER config,
    ADD CONSTRAINT chk_card_appearance_object CHECK (JSON_TYPE(appearance) = 'OBJECT' OR appearance IS NULL);
