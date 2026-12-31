# webStation 部署与恢复手册

本版本供内网部署和上线前演练。Compose 只运行一个 webStation 应用，不启动 MySQL 或 Redis；`prod` 会话 Cookie 要求 HTTPS。先用同版本应用执行 Flyway 到 V19。整站备份由部署者停机执行，与个人后台的 JSON 导出是两回事。暂不提供旧生产数据兼容、第三方插件安装或自动升级。

**从 V18 升级到 V19** 前，用 V18 对应版本的备份工具停机备份。V19 将时钟和天气目录拆为独立模板。升级不改写卡片或布局，迁移后请检查组件库、历史默认值和上下架状态。

**升级到 V16 前**，先用旧版本配套工具备份。迁移保留个人卡片与布局，清除旧公开标记，新访客页初始为空。管理员需从「站点 → 访客工作区」重新配置并发布。V16 整站备份包含该工作区，个人 JSON 不包含。V15 的图床配置和远端文件定位信息随数据库一起备份，远端文件须由图床单独备份。备份包可能含图床密钥，须按敏感资料保管。

镜像和 Compose 默认启用生产配置 [application-prod.yml](../backend/src/main/resources/application-prod.yml)，与本地默认的 [application-dev.yml](../backend/src/main/resources/application-dev.yml) 分开。连接串、用户名、密码由部署环境提供，不在生产 YAML 中保存实际值；缺项时拒绝启动。裸 JAR 使用生产配置时，需要在运行 `migrate`、`admin init` 和 Web 服务前设置 `SPRING_PROFILES_ACTIVE=prod`。

## 接入现有 MySQL

1. 准备专用空库 `webstation`（MySQL 8.4 / InnoDB / `utf8mb4`）。给迁移账号该库的 DDL/DML 权限；给常驻账号该库所需的 `SELECT`、`INSERT`、`UPDATE`、`DELETE` 权限（就绪检查需要读取 `flyway_schema_history`）。不要使用 MySQL root 或授予其他库权限。
2. 确保容器可通过私有网络访问 MySQL；容器里的 `127.0.0.1` 不是宿主机。可用既有 Docker 网络或部署者提供的私有地址，不要把 MySQL 端口映射到公网。按既有数据库配置启用和验证 TLS。
3. 从仓库根目录将 `deploy/.env.example` 复制为 `deploy/.env`，设权限 `0600`，填写常驻账号配置。实际文件已从 Git 和 Docker 构建上下文排除。Compose 默认只将服务端口映射到宿主机 `127.0.0.1:8080` 并创建命名卷。希望直接在宿主机备份时，可先创建独立目录并设为 UID/GID `10001:10001` 私有可读写，再把其绝对路径填入 `WEBSTATION_DATA_SOURCE`。改挂载路径不会自动搬运原有数据。
4. 不需要为时区做任何设置。应用把每个数据库连接的时区固定为 UTC，并同步设置 MySQL 会话时区；应用容器的时区、JVM 时区和 MySQL 服务器的时区可以各不相同，界面上的时间按访问设备的时区显示。连接串里不必带时区参数，带了也会被应用内的设置覆盖。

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
docker compose --env-file deploy/.env -f deploy/compose.yml up -d --no-build
```

`admin init <username>` 用当前终端交互读取并确认口令，请保留 TTY，不用管道、不加密码参数。它只允许初始化第一个管理员；重复运行会拒绝，不覆盖已有账号。

```bash
curl --fail --silent http://127.0.0.1:8080/livez
curl --fail --silent http://127.0.0.1:8080/readyz
curl --fail --silent http://127.0.0.1:8080/api/home
```

`/livez` 不检查数据库；`/readyz` 检查应用要求的 Flyway 版本、数据库连通性和数据目录读写，失败返回 `503`，不会修改表结构。镜像 `HEALTHCHECK` 直接检查 `/readyz`，无需额外安装探针。不再需要 Node.js 或 Redis。`/data` 必须支持同目录原子重命名，不能映射成静态网站目录。Docker 状态 `unhealthy` 用于诊断和告警，**不会**仅因探针失败而自动重启。

发布前分别构建和启动 Linux 两个架构的镜像，使用不可复用的发布标签（或保存摘要），并保留旧镜像供恢复。可在发布机用 Buildx 单独加载验证，下面命令不上传任何镜像：

```bash
docker buildx build --load --platform linux/amd64 -t webstation:0.1.0-p12-amd64 .
docker buildx build --load --platform linux/arm64 -t webstation:0.1.0-p12-arm64 .
```

镜像源受限时可用 `--build-arg NODE_IMAGE=...`、`JAVA_BUILD_IMAGE=...`、`JAVA_RUNTIME_IMAGE=...` 指定可信同步源的相同官方镜像，或固定这些基础镜像摘要。不要打包 `deploy/.env`、本地配置、备份、日志和数据库目录。

## HTTPS、缓存与监控

- 将 [Nginx 示例](nginx.conf.example) 加到已有反代，替换域名、证书路径和私有上游地址；用 `nginx -t` 校验后重载。浏览器从 HTTPS 访问；HTTP 只做 HTTPS 重定向，数据库和应用回环端口都不对公网开放。生产 Cookie 保持 `Secure`、`HttpOnly`、`SameSite=Lax`。
- 反代覆盖客户端转发头，应用默认不采信它们。默认按实际 TCP 对端限流，经过反代的请求可能共用一个 IP 配额。**不要**为了取得客户端 IP 随意信任 `X-Forwarded-For`；上线前选择受控代理链或在入口另设按实际连接地址的保护，复测不同客户端及共享出口网络的配额。示例未开放代理地址信任。
- 有一处例外，需要部署者显式开启：设置 `WEBSTATION_TRUST_FORWARDED_FOR=true`（Compose 已接入该变量）后，应用读取 `X-Forwarded-For` 的最后一项，用来告诉已登录用户「你现在像是在内网」，首页据此在内外网地址之间自动选择。它只影响这个提示，不用于限流、授权或审计，应用也不保存访客地址；即使被伪造，也只影响伪造者自己。开启前确认应用端口只对该反代开放，且反代会覆写 `X-Forwarded-For`（示例配置就是这样写的）。示例反代前面还有 CDN 时，需先在反代上还原真实访客地址（如 Nginx 的 `real_ip` 模块），否则所有人都会被判为外网。不开启时，首页只按浏览器访问所用的地址判断：用内网地址打开即为内网，用公网域名打开即为外网。
- 不给 `/api/home`、`/api/assets/**`、`/api/public/assets/**` 或其他 API 配代理/CDN 共享缓存。只给带指纹的 `/assets/**` 长缓存；示例压缩 HTML/CSS/JS，不缓存可撤回的响应。反代请求体上限 `17m` 覆盖个人导入 16 MiB、背景批量请求 `8 × 2 MiB + 33 B`，应用仍独立校验授权与大小。
- 未登记的页面地址由应用返回状态码 `404` 和前端页面，显示「页面不存在」。示例里的 `proxy_intercept_errors off` 要保留，否则反代可能用自己的错误页替换它；不要在反代上把 `/api/` 回退到 `index.html`，接口和缺失文件的错误保持 JSON。
- 从回环地址探测 `/livez` 和 `/readyz` 并对持续失败告警。反代日志按固定路由类别记录状态、耗时与字节数，用来排查 `/api/home` 延迟、`5xx` 和注册/登录 `429`，不记录查询串、Cookie、请求体或账号；如果额外启用错误日志或追踪，限制访问权限和保留期。
- 宿主机用 `docker compose ps`、`docker stats --no-stream`、`df -h` 和数据库监控看容器健康、内存、卷余量和 MySQL 连接。用 `JAVA_TOOL_OPTIONS` 按目标主机的混合负载结果调整堆；容器内存需另留本地内存、线程和文件缓存余量。至少对备份超期、磁盘逼近耗尽或持续就绪失败报警。当前不附带 Prometheus、Redis 或常驻备份代理。

## 停机整站备份与恢复

工具 [site_backup.py](site_backup.py) 在**部署者的维护机**上运行，要求 POSIX、Python 3.9+、官方 MySQL 8.4 `mysql` / `mysqldump` 客户端，运行应用的镜像不需要这些工具。仅支持与此工具匹配的 **V19** 专用 InnoDB 业务库；登记在图床（`storage_type` 非 `local`）的图片对象不在本地数据卷，不进入备份包，需按图床自身机制留存；不要在该库另建自定义视图、触发器或例程。备份含账号哈希、联系方式、私有地址和媒体，**只接受可信来源**，不要公开、入 Git 或发送至无权限的服务。清单校验只能发现损坏，不是签名或加密；校验后离机加密保存，并保管对应镜像、部署配置和解密密钥（数据库密码不在备份内）。

### 1. 停机并备份

1. 预先准备业务库和媒体卷同时处于维护窗口。停止 webStation 以及对该库、数据目录的所有写入（含迁移、管理 CLI、额外实例和计划任务），反代先关闭入口或返回维护页。`--offline` 只是部署者确认，不代替停机。两个 SQL 导出和文件复制期间不得写入，直到命令结束。
2. 分别准备来源和恢复目的的 MySQL `[client]` 选项文件，权限 `0600` 或 `0400`，当前维护用户持有。备份账号只需来源业务库的 `SELECT`；恢复账号只授予新库 `SELECT, CREATE, INSERT`。常驻账号仍只用 DML；不要用 root、共享账号或在命令行写密码。

```ini
[client]
host=mysql.internal.example
port=3306
user=webstation_backup
password=在安全目录内填写实际密码
ssl-mode=VERIFY_IDENTITY
ssl-ca=/secure/mysql-ca.pem
```

宿主目录部署示例（路径、库名和实际运行的镜像标签按站点填写，备份父目录应预先设成私有目录）：

```bash
docker compose --env-file deploy/.env -f deploy/compose.yml stop webstation
python3 deploy/site_backup.py backup --offline \
  --defaults-file /secure/webstation/backup.cnf --database webstation \
  --storage /srv/webstation/current --bundle /secure/webstation/snapshots/2026-12-12 \
  --release webstation:0.1.0-p12
python3 deploy/site_backup.py verify --bundle /secure/webstation/snapshots/2026-12-12
```

默认命名卷也可备份：先从 `docker inspect <已停止的应用容器>` 对照 `/data` 的 `Mounts` 确认实际卷名，对**确定的卷**做只读拷贝；把 `--storage` 指向私有暂存目录，完成后清理暂存。以下只读取原站点已有的 `media/`，不要把未知来源的压缩包作为输入：

```bash
# 先核对 $volume 和 $image 对应停止的应用，避免拼错卷名而新建一个空卷。
docker volume inspect "$volume" >/dev/null
umask 077
stage=$(mktemp -d /secure/webstation/stage.XXXXXXXX)
set -o pipefail
docker run --rm --network none --read-only \
  --mount "type=volume,source=$volume,target=/data,readonly" \
  --entrypoint tar "$image" -C /data -cf - media | tar -xf - -C "$stage"
# 拷贝成功后在仍然停机的情况下用 --storage "$stage" 做备份，并清理该暂存目录。
```

成功的备份有 `manifest.json`、`database.sql` 和当前引用的 `media/` 文件（背景含桌面、移动两版）。数据库保留业务数据、发布许可和 Flyway 历史；会话、会话属性和个人导入任务保留表结构但不导出行，也不复制 `imports/` 和未绑定或废弃的图片文件。未引用的图片登记保留在业务库，恢复后由正常清理规则回收。缺失的图片引用会使备份失败，不静默跳过。复核备份后可重新启动原应用。

### 2. 恢复到新库和新目录

1. 保持原站点、数据和备份不动；不要让服务向恢复目标写入。新建**未迁移的空库**，字符集 `utf8mb4`，排序规则使用 `verify` 输出的值（例如 `utf8mb4_0900_ai_ci`）。选择一个未曾存在的新数据目录，父目录需已存在。**不要先执行 `migrate` 或 `admin init`。**
2. 先离线校验目录，再恢复。工具在任何 SQL 执行前校验 SQL 及全部图片，拒绝不匹配的版本、目录、文件、摘要、已存在的数据目录及非空目标库；SQL 执行后复核表集合、版本、图片引用和三个空的临时表。

```bash
python3 deploy/site_backup.py verify --bundle /secure/webstation/snapshots/2026-12-12
python3 deploy/site_backup.py restore --offline \
  --defaults-file /secure/webstation/restore.cnf --database webstation_recovered \
  --storage /srv/webstation/recovered --bundle /secure/webstation/snapshots/2026-12-12
# 只在成功后授权新的目录给容器进程；不要对原卷改权限。
sudo chown -R 10001:10001 /srv/webstation/recovered
```

3. 在独立 Compose 项目 / 端口验证：使用清单记录的应用版本、新库的常驻连接账号及 `WEBSTATION_DATA_SOURCE=/srv/webstation/recovered`；裸 JAR 改 `WEBSTATION_STORAGE_ROOT`。复核 `/readyz`、两个账号的旧数据和相互隔离、访客发布列表、公开与私有图片、过期会话和个人导入单。用已有账号重新登录；**确认旧 Cookie 不可用**。验证成功才将入口切到这一对数据库和数据目录。
4. 任一步失败都不要启动目标。在 MySQL 中 DDL 不能整体回滚；执行阶段失败可能留下部分表，工具不会清空数据库。查因并重新准备空库与新目录，不在部分恢复目标上强行重复。不要拷回原站点也不要向非空库追加导入。

### 3. 升级与回滚

停旧服务，先备份这一对数据库和媒体并验证；准备固定标签的新镜像，用迁移账号运行新镜像的 `migrate` 再启动常驻账号。无数据库改动时无须每次启动都迁移；重复执行已到目标版本的迁移不应新增记录。保留已有管理员、账号、配置、布局和组件目录，不重新初始化。监测 `/readyz`、首页、登录、管理员及文件读取；如果数据库版本已经前进，不直接把旧镜像指向新库，改用备份恢复成对的新库与媒体后再起旧镜像。

## 公网开放前检查

[PLAT-12 隔离验收记录](../docs/plat12-acceptance.md) 不等于真实环境的验收。发布前要在未接入 LAN/VPN 的网络检查真实域名证书、HTTP 跳转、匿名首页/帮助/隐私/注册和私有隔离，复核限流与配额及反代缓存。运营者须另行公布可实际联系的隐私/滥用反馈渠道并制定备份保留与演练规则；当前没有内置在线反馈入口，不使用任何账号的私人联系方式作为运营联系信息。在目标主机和正式 MySQL 网络复测容量、首页性能和告警。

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

此处的明文 JDBC 连接选项仅用于回环地址的一次性测试库，不用于部署。集成测试会建表并插入测试账号、工作区、卡片、布局和媒体登记，使用独立临时媒体目录，覆盖归属隔离、并发保存、事务回滚与配额；完成后可删除临时库。GitHub CI 使用一次性 MySQL 服务，并分别验证 JAR、备份工具保护检查及 Linux 双架构镜像冒烟。运维工具单元测试：`python3 -B -m unittest discover -s deploy/tests`。

## 天气服务

确认 Open-Meteo 服务条款适用于部署用途后，可在 Compose 环境中设置 `WEBSTATION_WEATHER_ENABLED=true`。默认关闭。预警仅覆盖 NWS 服务地区，其他地区显示暂不可用。详见 [天气组件](../README.md#天气组件)。

和风 API Key 存在业务库中，整站备份包含该凭据，请加密保管。
