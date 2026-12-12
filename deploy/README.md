# webStation 开发期部署和验证

本阶段只用于内部验证，支持账号会话、本人联系方式和头像、管理员站点管理、私有链接卡、个人 24 列布局、按入口择址、访客发布、站点及个人外观和组件目录维护及个人 JSON 备份恢复。尚不提供第三方插件安装或生产旧数据迁移。Compose 不启动 MySQL 或 Redis；`prod` 会话 Cookie 要求浏览器通过 HTTPS 访问，不能用明文 HTTP 验证生产登录。先执行 Flyway 到 V10。反代不能缓存可撤回的 `/api/home`、私有 `/api/assets/**` 或 `/api/public/assets/**` 响应。

镜像和 Compose 默认启用生产配置 [application-prod.yml](../backend/src/main/resources/application-prod.yml)，与本地默认的 [application-dev.yml](../backend/src/main/resources/application-dev.yml) 分开。连接串、用户名、密码由部署环境提供，不在生产 YAML 中保存实际值；缺项时拒绝启动。裸 JAR 使用生产配置时，需要在运行 `migrate`、`admin init` 和 Web 服务前设置 `SPRING_PROFILES_ACTIVE=prod`。

## 接入现有 MySQL

1. 准备专用空库 `webstation`（MySQL 8.4 / InnoDB / `utf8mb4`）。给迁移账号该库的 DDL/DML 权限；给常驻账号该库所需的 `SELECT`、`INSERT`、`UPDATE`、`DELETE` 权限（就绪检查需要读取 `flyway_schema_history`）。不要使用 MySQL root 或授予其他库权限。
2. 确保容器可通过私有网络访问 MySQL；容器里的 `127.0.0.1` 不是宿主机。可用既有 Docker 网络或部署者提供的私有地址，不要把 MySQL 端口映射到公网。按既有数据库配置启用和验证 TLS。
3. 从仓库根目录将 `deploy/.env.example` 复制为 `deploy/.env`，设权限 `0600`，填写常驻账号配置。实际文件已从 Git 和 Docker 构建上下文排除。Compose 默认只将服务端口映射到宿主机 `127.0.0.1:8080`。

```bash
cp deploy/.env.example deploy/.env
chmod 600 deploy/.env
# 修改 deploy/.env 中的 URL、用户名和密码后再运行。
docker compose --env-file deploy/.env -f deploy/compose.yml build
```

用同一镜像执行数据库迁移；用子 shell 防止迁移凭据误用于常驻容器：

```bash
(
  export SPRING_DATASOURCE_USERNAME=webstation_migrator
  printf '迁移账号密码：'; read -r -s SPRING_DATASOURCE_PASSWORD; printf '\n'
  export SPRING_DATASOURCE_PASSWORD
  docker compose --env-file deploy/.env -f deploy/compose.yml run --rm webstation migrate
)

docker compose --env-file deploy/.env -f deploy/compose.yml run --rm webstation admin init StationOwner
docker compose --env-file deploy/.env -f deploy/compose.yml up -d
```

`admin init <username>` 用当前终端交互读取并确认口令，请保留 TTY，不用管道、不加密码参数。它只允许初始化第一个管理员；重复运行会拒绝，不覆盖已有账号。

```bash
curl --fail --silent http://127.0.0.1:8080/livez
curl --fail --silent http://127.0.0.1:8080/readyz
curl --fail --silent http://127.0.0.1:8080/api/home
```

`/livez` 不检查数据库；`/readyz` 检查应用要求的 Flyway 版本、数据库连通性和数据目录读写，失败返回 `503`。容器以 UID/GID `10001:10001` 运行；如果用宿主目录替换命名卷，要提供该用户可读写、支持同目录原子重命名的 `/data`。重编码的头像、Logo 和背景桌面/移动版位于其中的 `media/`，不能映射为静态网站目录。若反代限制请求体，批量背景入口的上限需覆盖 8 张各 2 MiB 的原件及 33 字节帧头。备份须同时保留关联的 MySQL 数据与文件。个人导入只临时使用数据卷的 `imports/`，不可映射到静态网址；反代请求体需允许最多 16 MiB 的个人备份，整站备份不保留这类暂存和预检单。首页及帮助、隐私说明从同一 JAR 提供；Node 只用于镜像构建。Flyway 不会在常驻应用启动时运行。

本机可构建宿主架构镜像；需要发布 `amd64`/`arm64` 时，在发布机用 Buildx 构建并分别冒烟验证。暂不提供自动升级或自动备份脚本；开始持有正式数据后再按技术文档演练备份恢复。接入公网之前必须完成后续阶段的认证、限流与运营配置，并加 HTTPS 反代。

## 隔离 MySQL 集成测试

日常执行 `(cd backend && ./mvnw -B -ntp test)` 不需要数据库。完整集成测试先构建 Vue，再把以下变量指向**每次新建的临时 MySQL 8.4 空库**。测试只接受 `localhost`/`127.0.0.1` 与 `webstation_test_*` 库名，且会拒绝已有表的库；测试不清空或删除库。

```bash
(cd frontend && npm ci && npm run build)

export WEBSTATION_TEST_MYSQL_URL='jdbc:mysql://127.0.0.1:13316/webstation_test_local?sslMode=DISABLED&allowPublicKeyRetrieval=true'
export WEBSTATION_TEST_MYSQL_USERNAME='webstation_test'
printf '临时库密码：'; read -r -s WEBSTATION_TEST_MYSQL_PASSWORD; printf '\n'
export WEBSTATION_TEST_MYSQL_PASSWORD
(cd backend && ./mvnw -B -ntp -Pmysql-it clean verify)
```

此处的明文 JDBC 连接选项仅用于回环地址的一次性测试库，不用于部署。集成测试会建表并插入测试账号、工作区、卡片、布局和媒体登记，使用独立临时媒体目录，覆盖归属隔离、并发保存、事务回滚与配额；完成后可删除临时库。GitHub CI 使用一次性 MySQL 服务，并验证 JAR 与 Docker 构建。
