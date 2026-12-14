# webStation

可自托管、支持多人独立使用的浏览器导航页。导航展示与个人管理后台分开，用户可在同一处管理和打开分散在 NAS、家用服务器及外部网站上的服务。

## 当前进度：P1.5 · PLAT-13 界面按新版原型返工

| 内容 | 状态 |
| --- | --- |
| 正式应用 | 支持访客首页、Flyway 建表、管理员本地初始化、账号会话、本人联系方式和头像。管理员可在「个人工作区 → 站点 → 站点管理」维护注册开关、账号状态、会话、内网入口和审计记录。登录用户可在「工作区 → 数据管理」维护链接卡，在「布局配置」使用 24 列画布、预览并保存到自己的首页。首页可切换网络模式并按有效地址打开链接卡。指定展示工作区的管理员可发布或撤回卡片，访客只看已保存的公开部分。管理员可设置默认外观，普通账号可为本人分别覆盖站名、Logo、备案、显示开关和背景图库。管理员可维护内置组件默认值与上下架状态。登录后可把已保存的导航配置导出为 JSON，并预检、确认恢复。 |
| 界面 | 正式应用的配色、外壳、页面布局和交互方式以新版可点击原型为准：墨绿主题、带侧栏的「个人工作区」后台、弹窗确认和右下角的轻提示。 |
| 部署 | 单个应用容器接入现有 MySQL，不依赖 Redis。部署者可停机备份并恢复业务库与引用的图片；整站恢复后所有用户需要重新登录。 |
| 未开放 | 链接卡图标编辑、其他卡片和浏览器书签导入留待下一阶段。公网开放前仍需在真实环境验收。 |
| 交互原型 | `docs/prototypes/` 中的 HTML 原型独立存在，只用于评审交互，不连接正式 API。其中只有可点击页面和 `station.css` 是现行原型，较早的 `01`–`09` 编号设计图及 `styles.css` 已作废，清单见 [原型说明](docs/prototypes/README.md)。不要向原型输入真实账号信息。 |

**当前版本只用于本地开发与内部验证，不要直接开放公网。** 功能规划见 [PRD v0.20](docs/requirements.md)，实施阶段和接口约定见 [技术开发文档](docs/technical-design.md)。范围及验收记录见 [平台开发计划](docs/platform-development-plan.md)。

## 数据库连接配置

| 环境 | 配置文件 | 使用方式 |
| --- | --- | --- |
| 开发 `dev` | [application-dev.yml](backend/src/main/resources/application-dev.yml) | 默认启用，示例为 `127.0.0.1:3306/webstation_dev` 和账号 `webstation_dev`。本机连接设置可放在 `backend/config/application-dev.local.yml`，或通过 `SPRING_DATASOURCE_*` 注入。 |
| 生产 `prod` | [application-prod.yml](backend/src/main/resources/application-prod.yml) | Docker/Compose 自动启用；裸 JAR 启动前设置 `SPRING_PROFILES_ACTIVE=prod`。部署时提供 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`，缺项拒绝启动。 |
| 通用 | [application.yml](backend/src/main/resources/application.yml) | 放连接池、Flyway、HTTP 等共用设置，不放环境专用连接信息。 |

从仓库根目录或 `backend/` 启动时，`dev` 会自动读取存在的本机覆盖文件。该文件不受 Git 跟踪，也不会打进 JAR 或镜像；其结构与开发模板中的 `spring.datasource` 相同。环境变量可以覆盖 YAML。Compose 使用不受 Git 跟踪的 `deploy/.env`。`migrate`、`admin init` 和 Web 进程应使用同一个环境和数据库地址。

## 本地构建与启动

准备 **JDK 21、Node.js 24** 和独立的 **MySQL 8.4 空库**；无需 Redis。不要使用现有应用的数据库做开发或测试。

```bash
(cd frontend && npm ci && npm test && npm run build)
(cd backend && ./mvnw -B -ntp clean verify)
```

从仓库根目录运行。已有本机覆盖文件时，不用重复配置连接；否则在本机文件中设置或使用下面的环境变量。账号需在开发专用库内有建表和数据读写权限。

```bash
export SPRING_PROFILES_ACTIVE=dev
# export SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:3306/webstation_dev'
# export SPRING_DATASOURCE_USERNAME='webstation_dev'
# 如本机配置没有密码，取消下面两行注释，从终端输入。
# printf '开发库密码：'; read -r -s SPRING_DATASOURCE_PASSWORD; printf '\n'
# export SPRING_DATASOURCE_PASSWORD
mkdir -p data
export WEBSTATION_STORAGE_ROOT="$PWD/data"

java -jar backend/target/webstation.jar migrate
java -jar backend/target/webstation.jar admin init StationOwner
java -jar backend/target/webstation.jar
```

- `migrate` 是显式的一次性命令，重复执行不会重建已有表。应用常驻进程不自动迁移。`admin init` 必须在交互终端中运行，没有默认密码，也不接受通过参数或环境变量传入口令。初始化会在同一事务创建管理员和其展示工作区，不开放 HTTP 初始化接口。
- 已经执行的 Flyway 脚本不要改动（包括注释），以免校验失败；表结构变更用新的版本脚本。
- 数据库仍要求 **V10**，PLAT-12 和 PLAT-13 都没有新增迁移。空库或数据库尚未到 V10 时，停止旧后端，先运行 `webStation-Flyway`（或新 JAR 的 `migrate`），再启动新后端。已有站点配置、组件目录、账号、卡片和布局保留，无需重新初始化管理员。
- 应用默认监听 `127.0.0.1:8080`。用 `/livez` 和 `/readyz` 检查进程及数据库/数据目录；在 `/login` 可用现有账号登录，开放注册时可进入 `/register` 创建普通账号，注册成功后回到登录页、不自动登录。`/workspace/account` 是登录后的账号设置（后台左侧栏「设置 → 账号设置」），可保存或清空自己的邮箱、手机号，也可凭当前密码修改密码，标题右侧可退出登录。改密后其他设备需重新登录。访客首页仍可直接打开。
- 登录后的后台名为「个人工作区」，由左侧栏、顶栏和内容区组成。侧栏分组列出页面：普通账号是「工作区」（布局配置、数据管理）和「设置」（站点配置、导入与导出、账号设置）；发布管理员的「设置」只有导入与导出、账号设置，另有「站点」组（站点配置、组件库、站点管理）。顶栏显示当前位置和「查看导航」。操作成功或失败用右下角的轻提示反馈；删除、下架、停用、还原草稿等会先弹出确认框，表单校验信息留在表单里。
- 打开「账号设置 → 个人资料」选择头像。支持静态 PNG、JPEG、WebP，原件最多 512 KiB；选图生成本人可见的暂存预览，点「保存资料」才更换。移除也需保存。访客和其他账号不能读取本人头像；未设置或图片无法加载时显示用户名首字母。
- 登录后点击头像菜单里的「站点配置」（`/workspace/appearance`），或从后台左侧栏进入（普通账号在「设置」组，管理员在「站点」组）。管理员修改站点默认，普通账号修改自己的覆盖，可逐项继承或点击「恢复站点默认」，保存后生效。图库最多 8 张、单张 2 MiB，可整批添加、排序或删除，并选择随机、轮播或固定背景。个人图库清空后继承站点；删除固定图后回退到图库第一张。导航的 Logo、名称和备案可以分别隐藏，不影响登录页、后台页眉或浏览器标题。
- 打开后台左侧栏「设置 → 导入与导出」（`/workspace/backup`），可下载本人已保存的 24 列布局、卡片（含未放置）和允许的图标。导出文件可能含私有地址，请妥善保管。导入需先预检（最多 16 MiB），预检结果在弹窗中显示，明确确认后整体替换卡片和布局；恢复卡片一律为私有，账号与站点外观保持不变。
- 登录后打开后台左侧栏「工作区 → 数据管理」（`/workspace/cards`）。页面顶部是我的卡片、首页已展示、尚未放置三张统计；列表的「内容」列显示每张卡的内、外网地址，只有本人可见。可按名称和类型查找、分页；新建和编辑在弹窗中完成，删除须在弹窗中确认，删除时也移除该卡的已保存位置。链接卡至少填写一个 HTTP(S) 地址，支持浅色、淡彩、深色和预览；预览不打开链接。新卡默认私有且未放置。
- 打开后台左侧栏「工作区 → 布局配置」（`/workspace/layout`），可将已有卡片放入画布，或用组件模板新建。从画布拖动/缩放，也可点「＋」后在属性表单按行列精确调整；拖动中的卡片变淡，落点用虚影表示。「预览首页」以整页浮层展示草稿并可切换宽度，本身不保存；「还原草稿」需要确认；只有「保存到首页」才更新个人首页。移出不删资料。保存遇到修订冲突时可检查最新版本并合并互不冲突的修改，不会自动覆盖。
- 首页点击网络文字可选「自动」「内网」「外网」。自动只按浏览器访问 webStation 的完整来源匹配内网入口；不匹配或未设置则走外网。当前地址缺失时先提示，不会自动改用另一种地址；双地址卡可点右侧「···」临时选地址，不改变全局模式。偏好只保存在当前浏览器、同一入口下的对应账号。
- 点顶栏头像可打开账号菜单：布局配置、数据管理、站点配置、账号设置和退出登录；发布管理员另有「查看访客页」。访客只见带圆点的外网状态和「登录」按钮；没有公开卡片时首页仍可打开。
- 首个管理员的工作区是站点指定展示来源。该管理员可在「数据管理」或「布局配置」勾选「设为公共（访客可见）」；新卡默认私有，标记后也须已保存到布局才公开。「查看访客页」在新标签页打开 `/?view=public`，不读取草稿。可在数据管理点「撤回公开」；移出并保存或删除也会让访客下一次请求不再收到卡片。访客只获得公开展示字段，链接无外网地址时不能点击。
- 管理员可在「站点管理 → 组件库」（`/workspace/admin/plugins`）维护已编译组件的名称、说明、默认样式和宽高；标识与版本只读。下架需二次确认，提交后拒绝旧新增表单，但已有卡片可继续编辑、摆放和公开展示。重新上架沿用之前的默认值，变更可在站点审计记录中查看。
- 管理员登录后可从后台左侧栏「站点 → 站点管理」（`/workspace/admin`）进入。「开放注册」开关切换后立即保存，内网入口是独立的表单。暂停注册不会影响已有账号；停用、恢复和撤销会话须先在弹窗中确认，停用不删除账号和工作区，恢复后需重新登录。唯一启用中的管理员不能停用，账号列表里那一行只显示说明文字。内网入口填浏览器实际用来访问 webStation 的来源（协议、主机及端口），不是卡片目标地址或 IP 网段；只用于择址，不授予权限。
- 前端开发时可在另一个终端运行 `(cd frontend && npm run dev)`，在同一个 Vite 地址浏览与登录。`/api` 通过同源代理转发到 `http://127.0.0.1:8080`；后端换端口时用 `WEBSTATION_DEV_API_ORIGIN` 指定目标。仅回环监听的 `dev` 可用本地 HTTP 会话；`prod` 保持 `Secure` Cookie，部署时使用 HTTPS。
- `/api/**` 的 JSON 使用统一响应结构，业务数据在 `data` 字段；前后端应同步更新，避免新前端连接旧后端。HTTP `204`、页面、文件和健康探针不套用业务包装。

## 部署与测试

- [单容器部署说明](deploy/README.md)：镜像构建、迁移和常驻账号、管理员初始化、Nginx HTTPS、停机备份恢复及监控。
- [PLAT-12 隔离验收记录](docs/plat12-acceptance.md)：真实整站恢复、双架构及首页性能实测；不替代公网验收。
- [Flyway 数据库迁移指南](docs/flyway.md)：脚本和迁移历史、项目执行链路、新增版本及失败排查。
- [隔离 MySQL 集成测试](deploy/README.md#隔离-mysql-集成测试)：测试 Flyway、Mapper、工作区隔离、事务回滚、受保护图片、配额及访客接口。使用一次性 `webstation_test_*` 空库；默认 Maven 测试不访问数据库。

## 目录结构

```text
frontend/  Vue 访客页面、路由、API 请求与共享显示组件
backend/   Spring Boot API、MyBatis-Plus Mapper、Flyway 迁移与测试
           Java 源码位于 src/main/java/wenrun/webStation/，可执行产物为 target/webstation.jar
Dockerfile Vue/JAR 多阶段打包，最终只运行 JRE 和应用
deploy/    单应用 Compose、反代示例、备份工具和部署手册
docs/      需求、技术方案和独立 HTML 原型
```

## 查看交互原型

从仓库根目录启动独立静态服务，例如 `python3 -m http.server 8090 --bind 127.0.0.1 --directory docs/prototypes`，打开 `http://127.0.0.1:8090/index.html`。正式应用的配色、外壳、页面布局和交互方式以这套可点击原型为准；哪些文件是现行原型、哪些已作废见 [原型说明](docs/prototypes/README.md)。原型中的时钟、便签、天气等属于后续阶段，原型截图不表示正式应用已实现这些功能。

产品需求变更须同时更新需求文档、技术方案及受影响说明，详见 [仓库协作说明](AGENTS.md)。布局与组件交互参考 [FlatNas](https://github.com/WenRun/FlatNas)，不复刻其全部功能。
