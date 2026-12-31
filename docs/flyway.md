# webStation 的 Flyway 数据库迁移指南

适用范围：MySQL 8.4 和本机开发环境 MySQL 8.0.46，Flyway V1–V19。本文介绍空库初始化、版本升级和故障排查；不涉及原型数据或旧布局导入。

> **本项目在发布步骤中显式执行 `migrate`，Web 服务启动时不自动改表。** 第一次准备环境时，先建库和授权，再执行迁移，然后初始化首个管理员，最后启动服务。

## 1. Flyway 解决什么问题？

Flyway 把建表、增加列或索引等数据库变更写成可版本控制的迁移脚本。开发、测试和生产库各有自己的迁移历史，但使用同一套脚本。因此，新库可以从零建立结构，已初始化的库可以只应用缺少的变更。

| 概念 | 含义 |
| --- | --- |
| 版本化脚本 | 命名形如 `V<版本>__<说明>.sql`，版本与说明之间有两个下划线。例如 `V1__platform_baseline.sql`。Flyway 按版本顺序执行，每个版本在同一目标库成功应用一次。 |
| 迁移历史 | Flyway 在目标库维护 `flyway_schema_history`，记录版本、脚本、校验和、执行时间、执行结果等，用来判断哪些脚本已执行、哪些还待执行。 |
| 校验 | `migrate` 默认先校验已执行的迁移记录与随应用发布的脚本，本项目未关闭该设置。版本化 SQL 一旦已在共享环境执行，就不要再改，后续变化应追加新版本。校验和检查的是**脚本**，不会对比数据库里每张表的实际结构。 |

Flyway 负责结构和必要的初始数据；MyBatis-Plus 负责账号、工作区等业务数据读写。Flyway 不等同于数据库备份，不会自动恢复被删数据，也不会把开发库内容复制到生产库。

## 2. webStation 的接入方式

### 2.1 依赖与脚本位置

- [后端 POM](../backend/pom.xml) 引入 `flyway-core` 和 `flyway-mysql`，前者执行迁移，后者提供 MySQL 支持。版本由 Spring Boot 的依赖管理决定；本地 P1.1 构建产物中的两个 Flyway JAR 均为 **12.11.0**。
- SQL 放在 [`backend/src/main/resources/db/migration/`](../backend/src/main/resources/db/migration)，即 Flyway 默认的 `classpath:db/migration`。打包后位于 `BOOT-INF/classes/db/migration/`，不需要在服务器另放一份建表脚本或安装 Flyway CLI。

### 2.2 命令实际走哪段代码？

```text
java -jar webstation.jar migrate
  → WebStationApplication.main(args)
  → BootstrapCommands 识别 migrate，启动非 Web Spring 上下文
  → 读取当前环境配置，取得同一个 Spring DataSource
  → DatabaseMigration.migrate(dataSource)
  → 校验并执行目标库尚未应用的脚本，记录结果
  → 打印本次执行项数、关闭上下文，退出（成功为 0，迁移失败为 1）
```

入口见 [BootstrapCommands.java](../backend/src/main/java/wenrun/webStation/bootstrap/BootstrapCommands.java)，核心调用见 [DatabaseMigration.java](../backend/src/main/java/wenrun/webStation/bootstrap/DatabaseMigration.java)：

```java
return Flyway.configure()
        .dataSource(dataSource)
        .validateMigrationNaming(true)
        .baselineOnMigrate(false)
        .cleanDisabled(true)
        .load()
        .migrate();
```

| 设置 | 项目中的意义 |
| --- | --- |
| `validateMigrationNaming(true)` | 文件名不符合迁移命名约定时报错，而不是悄悄跳过。 |
| `baselineOnMigrate(false)` | 不会自动把**没有 Flyway 历史的非空库**当成已管理的库；已有正确迁移历史的库仍可升级。`V1__platform_baseline.sql` 是普通版本化脚本，不是 Flyway 的 `baseline` 命令。 |
| `cleanDisabled(true)` | 禁止这个 Flyway 实例执行 `clean` 清库；它不替代数据库权限管理，也不免除对迁移 SQL 的审查。 |
| `spring.flyway.enabled: false` | [公共配置](../backend/src/main/resources/application.yml) 显式关闭 Spring Boot 自动迁移，不影响上面的手动 Java 调用。Spring SQL 初始化和 Spring Session JDBC 自动建表也关闭，避免多个机制同时管理 schema。 |

当前 `migrate` 使用 Java 中的设置与 Flyway 默认迁移目录。不要只在 Spring YAML 添加 `spring.flyway.locations` 就期待这条手动命令改目录；如需改变迁移行为，应检查 `DatabaseMigration` 的配置。项目 JAR 并不转发官方 Flyway CLI 的 `info`、`validate`、`repair` 或 `clean` 子命令。

### 2.3 当前库结构从哪里来？

初始脚本是 [V1__platform_baseline.sql](../backend/src/main/resources/db/migration/V1__platform_baseline.sql)，之后执行 [V2__standardize_table_definitions.sql](../backend/src/main/resources/db/migration/V2__standardize_table_definitions.sql)、[V3__add_user_profiles.sql](../backend/src/main/resources/db/migration/V3__add_user_profiles.sql)、[V4__add_admin_audit.sql](../backend/src/main/resources/db/migration/V4__add_admin_audit.sql)、[V5__add_card_instances.sql](../backend/src/main/resources/db/migration/V5__add_card_instances.sql)、[V6__add_layout_items.sql](../backend/src/main/resources/db/migration/V6__add_layout_items.sql)、[V7__add_protected_media.sql](../backend/src/main/resources/db/migration/V7__add_protected_media.sql)、[V8__add_appearance_settings.sql](../backend/src/main/resources/db/migration/V8__add_appearance_settings.sql)、[V9__add_plugin_catalog.sql](../backend/src/main/resources/db/migration/V9__add_plugin_catalog.sql) 和 [V10__add_workspace_import_jobs.sql](../backend/src/main/resources/db/migration/V10__add_workspace_import_jobs.sql)、[V11__remove_lan_origins.sql](../backend/src/main/resources/db/migration/V11__remove_lan_origins.sql)。V2 统一已有表的注释和 `id` 主键，去掉数据库外键；V3 至 V6 分别新增本人资料表、审计表、卡片实例表和布局位置表。V7 增加媒体登记与可空的头像、图标引用；V8 增加默认和个人外观、图库和背景媒体版本；V9 新增组件目录与审计的组件对象列，V10 新增个人恢复预检单，V11 删除已停用的内网入口列。V12、V13 增加时钟与搜索框目录，V14 增加卡片外观。V17 补充天气组件目录，不覆盖已有目录设置。V18 增加和风天气配置。[V19](../backend/src/main/resources/db/migration/V19__split_card_templates.sql) 拆分时钟和天气目录。升级前备份并停旧服务，升级后应有 20 个内置模板。旧上下架状态和尺寸覆盖下传各款，原默认款继承名称、说明，实例、布局和个人备份格式不变。[V15](../backend/src/main/resources/db/migration/V15__add_media_storage.sql) 保留主分支的图床存储字段。[V16](../backend/src/main/resources/db/migration/V16__guest_workspace.sql) 创建独立的空白访客工作区，切换站点引用，清除个人卡片的旧公开标记。升级前请备份，升级后从「站点 → 访客工作区」重新配置并发布。保留已保存站名、账号、头像、卡片、布局与会话。关联一致性由应用事务负责，已发布的迁移文件不改写。

| 对象 | 用途 |
| --- | --- |
| `users`、`workspaces` | 账号和工作区基础表，包含规范化用户名唯一约束、工作区所属账号等约束。 |
| `site_settings`、`site_appearance` | 站点设置和外观，并插入站点单例记录、默认站名 `webStation`；此时还未指定管理员展示工作区。 |
| `SPRING_SESSION`、`SPRING_SESSION_ATTRIBUTES` | 两表均使用自增 `id`，保留 Spring Session JDBC 使用的内部标识与唯一索引。应用删除会话或清理过期记录时一并删除属性，不依赖外键级联。 |
| `user_profiles` | V3 新增；单列 `id` 主键、`user_id` 唯一、邮箱与手机号可空。只保存本人联系资料，不参与登录或找回密码。 |
| `admin_audit` | V4 新增；保存站点管理动作、操作者、结果及请求追踪号，不保存个人资料、凭据或请求原文。 |
| `card_instances` | V5 新增；`id` 主键，关联工作区但不设外键。保存类型、配置版本、名称、样式和私有 JSON；不保存布局位置。 |
| `layout_items` | V6 新增；`id` 主键，不设外键。保存本人工作区中卡片的 24 列位置和尺寸，不回填、不保存草稿；先前的卡片仍未放置。 |
| `media_assets` | V7 新增；记录用途、所属工作区、缩略图尺寸、字节数和暂存状态。V7 还为本人资料和卡片增加可空的媒体引用，无外键，不回填旧数据。 |
| `workspace_appearance`、`appearance_gallery` | V8 新增；保存个人外观覆盖及有序的默认/个人图库，同时扩展 `site_appearance` 和 `media_assets`，保留既有数据。 |
| `plugin_catalog` | V9 新增；初始化已随代码发布的 `link`，存储上下架、默认值覆盖与修订号；后续迁移只补缺失类型，不能重置已有设置。 |
| `import_jobs` | V10 新增；记录本人预检的修订号、文件摘要、数量、有效期和成功结果，不存配置正文。 |
| `site_settings.lan_origins` | V11 删除。内网入口设置已停用，内外网改为自动识别；注册开关保留，工作区引用在 V16 由新访客工作区接管。 |
| `flyway_schema_history` | 由 Flyway 自己管理，不套用项目的 `id` 主键和注释规范。 |

**V1 不创建管理员或默认口令。** `admin init <username>` 是另一条本地命令：从交互终端读取口令，在业务事务里创建管理员、创建其个人工作区。应用启动后可用此账号在 `/login` 登录；升级到 V19 不要求重新初始化已有账号。

## 3. 如何运行

### 3.1 本地开发

先按 [README](../README.md) 构建 JAR，准备独立的 MySQL 开发空库及有权限的开发账号。裸 JAR 默认使用 [application-dev.yml](../backend/src/main/resources/application-dev.yml)，示例库为 `127.0.0.1:3306/webstation_dev`。本机设置可放在不进 Git、不打包的 `backend/config/application-dev.local.yml`，也可通过 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME` 和 `SPRING_DATASOURCE_PASSWORD` 覆盖。不要在 JDBC URL 或仓库里保存密码。

从仓库根目录运行：

```bash
export SPRING_PROFILES_ACTIVE=dev
# 如本机配置没有密码，取消下面两行注释，从终端输入。
# printf '开发库密码：'; read -r -s SPRING_DATASOURCE_PASSWORD; printf '\n'
# export SPRING_DATASOURCE_PASSWORD
mkdir -p data

java -jar backend/target/webstation.jar migrate &&
  java -jar backend/target/webstation.jar admin init StationOwner &&
  java -jar backend/target/webstation.jar
```

这里的「建库」指部署者先建立专用 schema 和用户授权，不要期待 V1 创建 MySQL 实例或替你授权。空库首次迁移会执行 V1–V19，报告 `本次执行 19 项`。已在 V18 的库只执行 V19，报告 `本次执行 1 项`，再执行就是 `0 项`。不用重建库；已初始化过管理员时跳过 `admin init`，迁移成功后直接启动应用。

### 3.2 Compose 部署

镜像与 Compose 自动选择 [application-prod.yml](../backend/src/main/resources/application-prod.yml)，由 `deploy/.env` 和部署环境提供 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`。裸 JAR 部署则显式设 `SPRING_PROFILES_ACTIVE=prod`。三个命令应指向**同一个目标库**，但迁移和日常运行应使用不同账号：

1. 先确认私有 MySQL 地址、schema 名和授权，按 [部署说明](../deploy/README.md) 准备环境和构建镜像。
2. 用**迁移账号**运行 `docker compose --env-file deploy/.env -f deploy/compose.yml run --rm webstation migrate`，它需要在目标 schema 上执行迁移 SQL 和维护迁移历史的权限。按部署说明在子 shell 内临时覆盖账号和密码，**不要把迁移账号留给常驻容器**。
3. 切回**常驻账号**执行 `admin init`（仅首次部署），随后 `up -d`。常驻应用使用业务 DML 权限，并需能读取 `flyway_schema_history`；无需给它建表或改表权限。

已有数据的版本升级前，应停应用及其他写入，先[成对备份业务库和引用图片](../deploy/README.md#停机整站备份与恢复)并核验，再使用新版本镜像迁移，成功后启动匹配版本的应用。迁移失败不要继续切换流量。当前就绪检查要求版本精确一致，不能用它假定新旧版本可同时对外服务。从整站备份恢复到空库时，包中已含 Flyway 历史，不要先跑迁移或重新初始化管理员；先使用同版本镜像验证，再按需升级。

## 4. 如何确认迁移成功

**先看命令退出码；再看应用的 `/readyz`。** 需要核对库状态时，可使用只读 SQL：

```sql
SELECT DATABASE() AS current_schema;

SELECT installed_rank, version, script, checksum, installed_on, success
FROM flyway_schema_history
ORDER BY installed_rank;
```

| 检查 | 当前实现 |
| --- | --- |
| `GET /livez` | 检查应用 HTTP 进程是否存活，不检查 MySQL、表结构或磁盘。 |
| `GET /readyz` | 检查数据目录存在且可读写，以及数据库迁移和站点数据是否就绪；通过返回 `200` / `UP`，否则返回 `503` / `DOWN`。 |
| 迁移版本判断 | [SiteMapper.xml](../backend/src/main/resources/mapper/SiteMapper.xml) 按 `installed_rank` 查最新一条记录，只有该条成功才取版本；[PublicSiteService](../backend/src/main/java/wenrun/webStation/site/PublicSiteService.java) 要求它等于 `REQUIRED_SCHEMA = "19"`，同时能读取站点名称。不会跳过最近的失败记录，也不会执行迁移或完整结构校验。 |

因此，「进程起来了」不表示「可以提供业务流量」。未迁移、连不上 MySQL、最后一条迁移失败、版本不匹配或数据目录不可写，都应优先查 `/readyz` 和部署日志。

## 5. 以后怎么增加迁移

1. **新增版本文件。** 先核对主分支和目标库已登记的最高版本，避免并行开发占用同一版本。 比如下次需要改变表结构时，新增 `V20__add_example_column.sql`，不要改写已执行的脚本或编辑历史表。新表、新列写清中文注释，主键为 `id`，使用索引和应用事务替代数据库外键。
2. **同步应用预期。** 提交需要该结构的代码，将 `PublicSiteService.REQUIRED_SCHEMA` 改为此次发布执行后的版本，例如 `"20"`。由于比较的是最新记录的版本，升级后仍使用只支持前一版本的旧 JAR，会被标记为未就绪。
3. **两条路径都测。** 在隔离 MySQL 测空库执行全套迁移、从上一版本升级并保留原有数据，再执行一次确认无待处理脚本。按新版本更新集成测试的迁移计数和包内脚本断言。现有 [WebStationMysqlIT](../backend/src/test/java/wenrun/webStation/WebStationMysqlIT.java) 覆盖 V1 到 V19 的数据保留、表结构、卡片 JSON 读写、布局原子写入、站点管理审计、媒体私有授权和绑定回滚、重复迁移、就绪状态和 JAR 资源；执行方式见[隔离 MySQL 测试说明](../deploy/README.md#隔离-mysql-集成测试)。
4. **使用同一发布产物。** 开发、CI 和生产使用同一套迁移文件；不同的是连接目标和权限，不是另写一套生产 SQL。不要为修复已经部署的结构去替换原脚本，优先编写新的修正版本并演练后发布。

## 6. 常见问题与安全处置

| 现象 | 怎么处理 |
| --- | --- |
| `migrate` 报连接或权限错误 | 确认当前 Profile、JDBC URL 中的库名、数据库是否已创建、网络与账号权限。生产缺少配置时补齐注入项，不临时改成连接开发库。 |
| 目标库非空，但没有迁移历史 | 先核对目标是不是 webStation 专用库，不要开启自动基线绕过保护，不清空已有数据。当前项目从专用空库开始；已有结构需要另外评审引入方案。 |
| 分支切换后出现 `FlywayValidateException` | 本项目 V15 是 `V15__add_media_storage.sql`，校验和 `-781385226`。访客页为 `V16__guest_workspace.sql`。若构建目录残留旧 `V15__guest_workspace.sql`，清理构建产物再构建。不要覆盖已执行的 V15，也不要用 repair 掩盖不同脚本的冲突。 |
| 校验和不匹配 | 核对数据库所使用的发布版本及现在的 JAR。若有人改了已执行脚本，从已发布版本恢复原内容，再用新版本做变更。不要手工改 `flyway_schema_history` 来强行通过。 |
| 某条 MySQL 迁移执行到一半 | 停止后续发布并保留日志。MySQL 多种 DDL 会隐式提交，一条 DDL 支持原子执行也不代表**整个脚本**可事务回滚。先检查实际结构和历史记录，再决定从备份恢复还是按 DBA 审核的步骤补救；不要盲目重跑或把换回旧 JAR 当成数据库回滚。 |
| 有人建议用 `repair` | 官方 `repair` 处理的是迁移历史元数据，**不会撤销已执行的 DDL 或补齐结构**。项目 JAR 不提供该命令；如确有需要，先备份、核对实际库结构，由 DBA 按官方流程处置。 |

## 官方参考

- Redgate Flyway：[版本化迁移](https://documentation.red-gate.com/flyway/flyway-concepts/migrations/versioned-migrations)、[迁移历史表](https://documentation.red-gate.com/flyway/flyway-concepts/migrations/flyway-schema-history-table)、[`migrate`](https://documentation.red-gate.com/flyway/reference/commands/migrate)、[迁移时校验](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-validate-on-migrate-setting)、[`repair`](https://documentation.red-gate.com/flyway/reference/commands/repair)、[自动基线设置](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-baseline-on-migrate-setting)。
- MySQL 8.4 参考手册：[会导致隐式提交的语句](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/implicit-commit.html)、[原子 DDL](https://docs.oracle.com/cd/E17952_01/mysql-8.4-en/atomic-ddl.html)。
