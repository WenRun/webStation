#!/usr/bin/env python3
"""停机状态下备份/恢复 webStation 整站；不接受用户上传的 SQL 或未知来源的备份。"""

import argparse
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import tempfile
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path


SCHEMA_VERSION = "15"
FORMAT = "webstation-site"
MANIFEST = "manifest.json"
DUMP = "database.sql"
VOLATILE_TABLES = ("SPRING_SESSION", "SPRING_SESSION_ATTRIBUTES", "import_jobs")
TABLES = set(VOLATILE_TABLES) | {
    "admin_audit", "appearance_gallery", "card_instances", "flyway_schema_history", "layout_items",
    "media_assets", "plugin_catalog", "site_appearance", "site_settings", "user_profiles", "users",
    "workspace_appearance", "workspaces",
}
UUID = r"[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"
MEDIA_PATH = re.compile(rf"media/([a-f0-9])/({UUID})(-mobile)?\.(png|jpg)")
COLLATION = re.compile(r"utf8mb4_[a-z0-9_]+")
RELEASE = re.compile(r"[a-zA-Z0-9][a-zA-Z0-9_.:/@-]{0,255}")
# 与 MediaAssetMapper.xml 的引用集合对应。换 schema 前必须复核新资源类型和引用位置；
# 以引用为起点 LEFT JOIN，使仍在引用但文件登记丢失的情况也会中止备份。
MEDIA_REFERENCES = """
    SELECT r.id, r.purpose, a.state, a.purpose, a.size_bytes, a.mobile_size_bytes, COALESCE(a.storage_type, 'local')
    FROM (
        SELECT avatar_asset_id AS id, 'avatar' AS purpose FROM user_profiles WHERE avatar_asset_id IS NOT NULL
        UNION SELECT icon_asset_id, 'card_icon' FROM card_instances WHERE icon_asset_id IS NOT NULL
        UNION SELECT logo_asset_id, 'logo' FROM site_appearance WHERE logo_asset_id IS NOT NULL
        UNION SELECT logo_asset_id, 'logo' FROM workspace_appearance WHERE logo_asset_id IS NOT NULL
        UNION SELECT asset_id, 'background' FROM appearance_gallery
    ) r LEFT JOIN media_assets a ON a.id = r.id
    ORDER BY r.id, r.purpose
"""


class BackupError(Exception):
    pass


def require(condition, message):
    if not condition:
        raise BackupError(message)


class Mysql:
    def __init__(self, options, database):
        require(re.fullmatch(r"[a-zA-Z0-9_]{1,64}", database)
                and database.lower() not in {"information_schema", "mysql", "performance_schema", "sys"},
                "请指定 webStation 的独立业务库，不接受系统库或特殊字符。")
        info = options.lstat()
        require(stat.S_ISREG(info.st_mode) and stat.S_IMODE(info.st_mode) in (0o400, 0o600)
                and info.st_uid == os.geteuid(),
                "MySQL 选项文件必须是当前用户持有的普通文件，权限为 0600 或更严格。")
        self.options = f"--defaults-file={options.absolute()}"
        self.database = database

    def run(self, tool, arguments, *, source=None, output=subprocess.PIPE):
        # 凭据只在私有选项文件中；错误输出可能含 SQL 字面值，不把它转发到终端或日志。
        env = dict(os.environ)
        env.pop("MYSQL_PWD", None)
        try:
            completed = subprocess.run([tool, self.options, "--no-login-paths", *arguments],
                                       stdin=source if source is not None else subprocess.DEVNULL,
                                       stdout=output, stderr=subprocess.DEVNULL, env=env, check=True)
        except FileNotFoundError:
            raise BackupError(f"未找到 {tool}，请安装 MySQL 8.4 客户端。") from None
        except subprocess.CalledProcessError:
            raise BackupError(f"{tool} 执行失败，请检查连接、该库权限和客户端版本。") from None
        return completed.stdout

    def query(self, sql):
        result = self.run("mysql", ["--batch", "--raw", "--skip-column-names", "--local-infile=0",
                                    "--default-character-set=utf8mb4", "--database=" + self.database, "-e", sql])
        return [line.split("\t") for line in result.decode("utf-8").splitlines()]

    def tables(self):
        return self.query("SELECT TABLE_NAME, TABLE_TYPE, COALESCE(ENGINE, '') FROM information_schema.TABLES"
                          " WHERE TABLE_SCHEMA = DATABASE()")

    def collation(self):
        rows = self.query("SELECT DEFAULT_COLLATION_NAME FROM information_schema.SCHEMATA"
                          " WHERE SCHEMA_NAME = DATABASE()")
        require(len(rows) == 1 and COLLATION.fullmatch(rows[0][0]), "仅支持 utf8mb4 的专用业务库。")
        return rows[0][0]

    def check_schema(self):
        tables = self.tables()
        require({name for name, _, _ in tables} == TABLES
                and all(kind == "BASE TABLE" and engine == "InnoDB" for _, kind, engine in tables),
                f"业务库表集合或存储引擎与 V{SCHEMA_VERSION} 不符。")
        rows = self.query("SELECT version, success FROM flyway_schema_history ORDER BY installed_rank")
        require(rows and rows[-1][0] == SCHEMA_VERSION and all(success == "1" for _, success in rows),
                f"Flyway 记录不符合 V{SCHEMA_VERSION} 或存在失败的迁移。")

    def dump(self, destination):
        # 先生成所有表的 DDL，再只导出持久表的数据。刻意不使用 --databases，避免 CREATE DATABASE / USE。
        flags = ["--single-transaction", "--skip-lock-tables", "--skip-add-locks", "--skip-add-drop-table",
                 "--skip-disable-keys", "--no-tablespaces", "--set-gtid-purged=OFF", "--column-statistics=0", "--skip-triggers",
                 "--skip-events", "--skip-routines", "--hex-blob", "--default-character-set=utf8mb4",
                 "--skip-comments"]
        with destination.open("xb") as output:
            self.run("mysqldump", [*flags, "--no-data", self.database, *sorted(TABLES)], output=output)
            self.run("mysqldump", [*flags, "--no-create-info", self.database,
                                   *sorted(TABLES - set(VOLATILE_TABLES))], output=output)

    def load(self, source):
        # 批处理 binary-mode 忽略 SQL 中的 mysql 本地命令；仍仅接受可信部署者自己的备份。
        self.run("mysql", ["--batch", "--binary-mode", "--skip-force", "--local-infile=0",
                           "--default-character-set=utf8mb4", "--database=" + self.database],
                 source=source, output=subprocess.DEVNULL)


def media_files(mysql):
    files = {}
    for asset, required_purpose, state, purpose, size, mobile_size, storage_type in mysql.query(MEDIA_REFERENCES):
        require(re.fullmatch(UUID, asset) and state == "BOUND" and purpose == required_purpose,
                "检测到未正确绑定的图片登记，请先修复引用。")
        # 图床（s3/webdav/imagehost）里的对象不在本地卷，随图床自身机制留存；备份与恢复校验都跳过。
        if storage_type != "local":
            continue
        stem = f"media/{asset[0]}/{asset}"
        if purpose == "background":
            files[stem + ".jpg"] = int(size)
            files[stem + "-mobile.jpg"] = int(mobile_size)
        else:
            files[stem + ".png"] = int(size)
    return files


def directory(path):
    require(path.is_dir() and not path.is_symlink(), f"需要真实目录（不能是符号链接）：{path.name}")


def check_file(path):
    require(path.is_file() and not path.is_symlink(), f"需要普通文件（不能是符号链接）：{path.name}")


def fingerprint(path, copy_to=None):
    # 一次流式读取并校验拷贝的实际内容，大库不整体读入内存。
    check_file(path)
    sha = hashlib.sha256()
    size = 0
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            sha.update(block)
            size += len(block)
            if copy_to is not None:
                copy_to.write(block)
    return {"size": size, "sha256": sha.hexdigest()}


@contextmanager
def new_directory(path):
    # 独占新目录，绝不覆盖旧目录。异常时只删除这次创建的目录。
    path.mkdir(mode=0o700)
    try:
        yield
    except BaseException:
        shutil.rmtree(path)
        raise


def copy_file(path, destination):
    destination.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    with destination.open("xb") as output:
        return fingerprint(path, output)


def backup(mysql, storage, bundle, release):
    require(RELEASE.fullmatch(release), "请填写镜像标签、摘要或构建提交号。")
    mysql.check_schema()
    collation = mysql.collation()
    directory(storage)
    require(not bundle.resolve().is_relative_to(storage.resolve()), "备份目录必须位于应用数据目录之外。")
    with new_directory(bundle):
        mysql.dump(bundle / DUMP)
        files = {DUMP: fingerprint(bundle / DUMP)}
        for name, size in media_files(mysql).items():
            directory(storage / "media")
            directory((storage / name).parent)
            files[name] = copy_file(storage / name, bundle / name)
            require(files[name]["size"] == size, f"图片大小与数据库登记不一致：{name}")
        manifest = {"format": FORMAT, "formatVersion": 1, "schemaVersion": SCHEMA_VERSION,
                    "createdAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                    "release": release, "collation": collation, "files": files}
        # 最后写入并原子发布清单；中断时没有完整清单的目录不是可用的备份。
        temporary = bundle / (MANIFEST + ".tmp")
        temporary.write_text(json.dumps(manifest, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
                             encoding="utf-8")
        temporary.rename(bundle / MANIFEST)
    return manifest


def unique_fields(pairs):
    result = dict(pairs)
    require(len(result) == len(pairs), "清单中存在重复字段。")
    return result


def read_manifest(bundle):
    directory(bundle)
    check_file(bundle / MANIFEST)
    manifest = json.loads((bundle / MANIFEST).read_text(encoding="utf-8"), object_pairs_hook=unique_fields)
    require(isinstance(manifest, dict) and manifest.get("format") == FORMAT
            and type(manifest.get("formatVersion")) is int and manifest["formatVersion"] == 1
            and manifest.get("schemaVersion") == SCHEMA_VERSION, "备份格式或数据库版本不受支持。")
    release = manifest.get("release")
    require(isinstance(release, str) and RELEASE.fullmatch(release), "清单缺少有效应用版本。")
    collation = manifest.get("collation")
    require(isinstance(collation, str) and COLLATION.fullmatch(collation), "清单中的排序规则不合法。")
    files = manifest.get("files")
    require(isinstance(files, dict) and DUMP in files, "清单缺少数据库文件。")
    for name, entry in files.items():
        require(isinstance(entry, dict) and type(entry.get("size")) is int and entry["size"] > 0
                and isinstance(entry.get("sha256"), str) and re.fullmatch(r"[a-f0-9]{64}", entry["sha256"]),
                "清单中的文件长度或摘要不合法。")
        if name != DUMP:
            match = MEDIA_PATH.fullmatch(name)
            require(match and match[1] == match[2][0] and (not match[3] or match[4] == "jpg"),
                    "清单包含不允许的文件路径。")
            if match[4] == "jpg":
                other = (name.removesuffix("-mobile.jpg") + ".jpg" if match[3]
                         else name.removesuffix(".jpg") + "-mobile.jpg")
                require(other in files, "背景图片必须同时包含桌面版和移动版。")
    return manifest


def check_tree(bundle, files):
    # 仅比对清单允许的真实文件树，不解压、不接受额外目录、软链接或设备文件。
    expected = {bundle / name for name in files} | {bundle / MANIFEST}
    parents = {parent for path in expected for parent in path.parents if bundle in parent.parents}
    actual = set()
    for root, dirs, names in os.walk(bundle, onerror=lambda error: require(False, error.strerror)):
        for name in dirs:
            path = Path(root) / name
            require(path in parents, "备份目录包含额外目录。")
            directory(path)
        for name in names:
            path = Path(root) / name
            check_file(path)
            actual.add(path)
    require(actual == expected, "备份文件与清单不一致（缺失或有额外文件）。")


def verify(bundle, manifest, *, sql_directory=None, storage=None):
    files = manifest["files"]
    check_tree(bundle, files)
    for name, entry in files.items():
        if storage is None:
            actual = fingerprint(bundle / name)
        else:
            destination = (sql_directory if name == DUMP else storage) / name
            actual = copy_file(bundle / name, destination)
        require(actual == entry, f"备份校验失败：{name}")


def restore(mysql, storage, bundle):
    manifest = read_manifest(bundle)
    require(not mysql.tables(), "目标库不是空库；不会覆盖或清理已有表。")
    require(mysql.collation() == manifest["collation"], f"目标空库的排序规则应为 {manifest['collation']}。")
    with new_directory(storage), tempfile.TemporaryDirectory(prefix=".webstation-restore-", dir=storage.parent) as work:
        staged = Path(work)
        # 先逐一检查并复制到私有位置，只有所有摘要匹配才执行 DDL，加载的正是已校验的 SQL 副本。
        verify(bundle, manifest, sql_directory=staged, storage=storage)
        # 拷贝耗时可能较长，写入前再确认；操作期间目标库仍必须由部署者独占。
        require(not mysql.tables(), "目标库已被占用；不会覆盖已有表。")
        try:
            with (staged / DUMP).open("rb") as sql:
                mysql.load(sql)
            mysql.check_schema()
            counts = mysql.query("SELECT " + ", ".join(f"(SELECT COUNT(*) FROM `{table}`)" for table in VOLATILE_TABLES))
            require(counts == [["0"] * len(VOLATILE_TABLES)], "恢复后的会话或导入暂存表不是空表。")
            files = {name: entry["size"] for name, entry in manifest["files"].items() if name != DUMP}
            require(media_files(mysql) == files, "恢复后的数据库图片引用与备份文件不匹配。")
        except (BackupError, OSError, KeyboardInterrupt, ValueError) as error:
            reason = str(error) if isinstance(error, BackupError) else "恢复过程中断或文件/数据错误。"
            raise BackupError(f"{reason} 目标库可能已写入；不要启动服务，请换新空库重试。") from None
    return manifest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for name in ("backup", "verify", "restore"):
        command = commands.add_parser(name)
        command.add_argument("--bundle", type=Path, required=True, help="备份目录（backup 时必须不存在）")
        if name == "backup":
            command.add_argument("--release", required=True, help="实际运行的镜像标签、摘要或构建提交号")
        if name != "verify":
            command.add_argument("--defaults-file", type=Path, required=True, help="私有 MySQL 客户端选项文件")
            command.add_argument("--database", required=True, help="源专用库或新建的空目标库")
            command.add_argument("--storage", type=Path, required=True, help="应用数据根路径（restore 时必须不存在）")
            command.add_argument("--offline", action="store_true", required=True,
                                 help="确认已停止涉及该库和媒体目录的应用、迁移及其他写入")
    args = parser.parse_args()
    # 文件 0600 / 目录 0700；备份含账号哈希、联系方式及私有地址，不落入仓库或公开目录。
    os.umask(0o077)
    try:
        if args.command == "verify":
            manifest = read_manifest(args.bundle)
            verify(args.bundle, manifest)
        else:
            mysql = Mysql(args.defaults_file, args.database)
            if args.command == "backup":
                manifest = backup(mysql, args.storage, args.bundle, args.release)
            else:
                manifest = restore(mysql, args.storage, args.bundle)
    except BackupError as error:
        parser.exit(1, f"操作失败：{error}\n")
    except FileExistsError:
        parser.exit(1, "操作失败：目标目录已存在，请使用新路径。\n")
    except (OSError, ValueError) as error:
        # 不回显操作系统异常里的绝对目录、SQL 或损坏的文件内容。
        parser.exit(1, f"操作失败：文件/数据格式错误（{type(error).__name__}）。\n")
    print(f"{args.command} 完成：V{manifest['schemaVersion']}，{len(manifest['files']) - 1} 个媒体文件，"
          f"版本 {manifest['release']}，排序规则 {manifest['collation']}。")


if __name__ == "__main__":
    main()
