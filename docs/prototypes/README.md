# 交互原型说明

`docs/prototypes/` 里保存着 webStation 的 HTML 原型。原型只用于评审交互和样式，不连接正式 API，状态只保存在当前浏览器；不要向原型输入真实账号信息。

## 现行原型

正式应用（PLAT-13 起）的配色、外壳、页面布局和交互方式以这一套为准，PRD 第 9 章引用的截图也取自这里。

自 PRD 0.29 起，原型中的坐标输入、卡片样式选择、发布开关和预置引擎单选仅用于回顾早期交互。正式版在画布移动和缩放，表单只编辑内容，搜索框可维护引擎列表及本地图标。

| 文件 | 内容 |
| --- | --- |
| `index.html` | 导航首页（登录视图）；加 `?view=public` 为访客视图 |
| `login.html`、`register.html`、`help.html`、`privacy.html` | 公开页面 |
| `layout.html` | 布局配置 |
| `data.html` | 数据管理 |
| `account.html` | 账号设置 |
| `backup.html` | 导入与导出 |
| `site-config.html` | 站点配置 |
| `admin.html` | 站点管理 |
| `components.html` | 管理员组件库 |
| `station.css` | 以上页面的全部样式，是设计令牌和各页面样式的来源 |
| `station-*.js` | 原型的页面脚本，只用于让原型可点击 |
| `plugins/` | 原型的卡片脚本：`link.js`，以及属于第二阶段的 `clock.js`、`memo.js`、`weather.js` |
| `grid-*.png`、`page-*.png` | 上述页面的截图 |

`grid-layout.png` 和 `grid-mobile-layout.png` 拍摄于画布改为正方形格子（PLAT-15）之前：这两张图里画布的格子仍是竖长方形、单行卡片仍带图标，以 `layout.html` 的现行效果和 PRD 的 `GRID-01` 为准；截图的其余部分仍有效。

`appearance.html`、`groups.html`、`support.html` 是兼容旧地址的跳转页（分别转到 `site-config.html`、`layout.html`，或把旧的页面代号映射到现行页面）。`setup.html` 是管理员初始化页的原型；正式版不提供网页初始化，管理员由命令行 `admin init` 创建。这些文件不作为界面依据。

## 已作废

`01-access.png` 至 `09-admin.png` 九张编号设计图以及 `styles.css` 是较早的一版设计，主题、外壳和交互都与现行原型不同，PRD 和技术开发文档都不再引用。它们保留在目录里只作历史记录，不要据此实现或验收。

## 与正式版的差别

原型是为了评审交互而做的，以下内容**不代表正式版的行为**：

- 时钟、便签、天气三类卡片，以及链接卡的备注和图标、浏览器书签导入，属于第二阶段，尚未实现。
- 原型里的测试账号、预置数据、GIF 背景和触屏拖拽只是演示。
- 正式版保留了 PRD 已定、原型没有画出的行为，例如注册后不自动登录、离开有未保存内容的页面时由浏览器确认、审计记录保留表格形式。
- 首页「自动」网络模式在原型里只按访问地址判断；正式版还会参考反向代理看到的访客地址（部署者开启后才生效）。
- 首页网络状态右上角的响应时间角标，原型量的是取一次静态文件的时间；正式版用专门的测速接口 `/api/ping`。

查看方式：从仓库根目录运行 `python3 -m http.server 8090 --bind 127.0.0.1 --directory docs/prototypes`，然后打开 `http://127.0.0.1:8090/index.html`。
