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
    ├── layout.html          布局配置
    ├── components.html      组件库
    ├── site-config.html     站点配置
    ├── account.html         账号设置（含头像）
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
- 导航页点击当前网络模式可选「自动、内网、外网」，与头像菜单使用同款无箭头弹层
- 账号设置可预览、更换和移除个人头像；未设置时显示用户名首字母
- 个人外观与配置导入导出
- 开放用户名 + 密码自助注册，邮箱与手机号可选
- 管理员维护公共组件模板、站点默认站名 / Logo / 备案与背景；仅管理员可发布公共卡片
- 访客未登录可浏览公共卡片

## 需求与文档同步

产品需求变更须同时更新需求文档、技术方案和受影响的使用说明，详见 [仓库协作说明](AGENTS.md)。

## 参考

布局与组件概念参考 [FlatNas](https://github.com/WenRun/FlatNas)，不复刻其全部功能。
