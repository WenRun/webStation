# webStation

可自托管、支持多人独立使用的浏览器导航页。导航展示与个人管理后台分离，用户自己管理、查找并打开分散在 NAS、家用服务器和外部网站上的服务。

## 项目现状

当前仓库处于**原型阶段**，包含产品需求文档、技术方案与可交互的 HTML 原型。

## 目录结构

```
docs/
├── requirements.md          产品需求文档（PRD）
├── technical-design.md      技术方案设计
└── prototypes/              可交互原型
    ├── index.html           导航首页
    ├── login.html           登录
    ├── register.html        自助注册
    ├── setup.html           初始化引导
    ├── groups.html          布局配置
    ├── components.html      组件库
    ├── appearance.html      站点配置
    ├── account.html         账号设置
    ├── admin.html           站点管理
    ├── data.html            数据管理
    ├── backup.html          导入与导出
    ├── help.html            使用帮助
    ├── support.html         支持
    ├── privacy.html         隐私告知
    └── plugins/             组件实现（链接 / 时钟 / 便签 / 天气）
```

## 本地预览原型

原型为纯静态页面，无需构建。直接打开 `docs/prototypes/index.html`，或起一个本地静态服务：

```bash
cd docs/prototypes
python3 -m http.server 8080
# 浏览器访问 http://localhost:8080
```

## 核心能力

- 每人一个默认私有的工作区，单张 24 列网格画布，卡片可拖放、缩放、配置
- 四类组件：链接、时钟、便签、天气
- 卡片内外网地址自动切换，个人外观与配置导入导出
- 开放用户名 + 密码自助注册，邮箱与手机号可选
- 管理员维护公共组件模板、站点默认站名 / Logo / 备案与背景；仅管理员可发布公共卡片
- 访客未登录可浏览公共卡片

## 参考

布局与组件概念参考 [FlatNas](https://github.com/WenRun/FlatNas)，不复刻其全部功能。
