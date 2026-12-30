import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock

from deploy import site_backup as ops

AVATAR = "a0000000-0000-0000-0000-000000000001"
BACKGROUND = "b0000000-0000-0000-0000-000000000002"
REMOTE_ICON = "c0000000-0000-0000-0000-000000000003"
REFERENCES = [[AVATAR, "avatar", "BOUND", "avatar", "3", "NULL", "local"],
              [BACKGROUND, "background", "BOUND", "background", "4", "2", "local"]]
# 图床（s3/webdav/imagehost）资产：登记在库、对象在外部，备份包与恢复校验都应跳过。
REMOTE_REFERENCES = REFERENCES + [[REMOTE_ICON, "card_icon", "BOUND", "card_icon", "5", "NULL", "s3"]]
FILES = {f"media/a/{AVATAR}.png": b"png", f"media/b/{BACKGROUND}.jpg": b"jpeg",
         f"media/b/{BACKGROUND}-mobile.jpg": b"jp"}


class SiteBackupTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.source = self.root / "source"
        self.target = self.root / "target"
        self.bundle = self.root / "bundle"
        self.source.mkdir()
        for name, data in {**FILES, "imports/temporary.json": b"temporary", "media/orphan.png": b"orphan"}.items():
            path = self.source / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
        self.mysql = Mock(spec=ops.Mysql)
        self.mysql.collation.return_value = "utf8mb4_0900_ai_ci"
        self.mysql.tables.return_value = []
        self.mysql.query.side_effect = lambda sql: REFERENCES if sql == ops.MEDIA_REFERENCES else [["0", "0", "0"]]
        self.mysql.dump.side_effect = lambda path: path.write_bytes(b"-- fixture SQL\n")

    def edit_manifest(self, edit):
        path = self.bundle / ops.MANIFEST
        data = json.loads(path.read_text())
        edit(data)
        path.write_text(json.dumps(data))

    def test_preserves_only_referenced_media_and_imports_verified_sql(self):
        manifest = ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        self.assertEqual(set(manifest["files"]), {ops.DUMP, *FILES})
        ops.verify(self.bundle, ops.read_manifest(self.bundle))
        self.mysql.load.side_effect = lambda source: self.assertEqual(source.read(), b"-- fixture SQL\n")
        ops.restore(self.mysql, self.target, self.bundle)
        self.mysql.load.assert_called_once()
        for name, data in FILES.items():
            self.assertEqual((self.target / name).read_bytes(), data)
        self.assertEqual({p.name for p in self.target.iterdir()}, {"media"})

    def test_tampered_media_rejected_before_sql_even_if_same_size(self):
        ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        (self.bundle / next(iter(FILES))).write_bytes(b"bad")
        with self.assertRaisesRegex(ops.BackupError, "校验失败"):
            ops.restore(self.mysql, self.target, self.bundle)
        self.mysql.load.assert_not_called()
        self.assertFalse(self.target.exists())

    def test_symlink_is_rejected_even_if_target_contains_expected_bytes(self):
        ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        path = self.bundle / next(iter(FILES))
        path.unlink()
        path.symlink_to(self.source / next(iter(FILES)))
        with self.assertRaisesRegex(ops.BackupError, "不能是符号链接"):
            ops.restore(self.mysql, self.target, self.bundle)
        self.mysql.load.assert_not_called()

    def test_bad_path_version_missing_variants_and_extra_files_rejected(self):
        manifest = ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        cases = [lambda m: m["files"].update({"../outside": m["files"][ops.DUMP]}),
                 lambda m: m.update(schemaVersion="9"),
                 lambda m: m["files"].pop(f"media/b/{BACKGROUND}-mobile.jpg")]
        for edit in cases:
            with self.subTest(edit=edit):
                (self.bundle / ops.MANIFEST).write_text(json.dumps(manifest))
                self.edit_manifest(edit)
                with self.assertRaises(ops.BackupError):
                    ops.read_manifest(self.bundle)
        (self.bundle / ops.MANIFEST).write_text(json.dumps(manifest))
        (self.bundle / "imports").mkdir()
        with self.assertRaisesRegex(ops.BackupError, "额外目录"):
            ops.verify(self.bundle, ops.read_manifest(self.bundle))
        self.mysql.load.assert_not_called()

    def test_missing_referenced_media_does_not_publish_backup(self):
        (self.source / next(iter(FILES))).unlink()
        with self.assertRaises(ops.BackupError):
            ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        self.assertFalse(self.bundle.exists())

    def test_remote_image_host_assets_are_skipped_by_backup_and_restore_checks(self):
        self.mysql.query.side_effect = lambda sql: REMOTE_REFERENCES if sql == ops.MEDIA_REFERENCES else [["0", "0", "0"]]
        manifest = ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        self.assertEqual(set(manifest["files"]), {ops.DUMP, *FILES})
        self.mysql.load.side_effect = lambda source: None
        ops.restore(self.mysql, self.target, self.bundle)
        self.assertEqual({p.name for p in self.target.iterdir()}, {"media"})

    def test_existing_backup_and_data_directories_are_not_replaced(self):
        ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        self.target.mkdir()
        marker = self.target / "keep"
        marker.touch()
        with self.assertRaises(FileExistsError):
            ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        with self.assertRaises(FileExistsError):
            ops.restore(self.mysql, self.target, self.bundle)
        self.assertTrue(marker.exists())
        self.mysql.load.assert_not_called()

    def test_nonempty_database_and_wrong_collation_not_touched(self):
        ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        self.mysql.tables.return_value = [("users", "BASE TABLE", "InnoDB")]
        with self.assertRaisesRegex(ops.BackupError, "不是空库"):
            ops.restore(self.mysql, self.target, self.bundle)
        self.mysql.tables.return_value = []
        self.mysql.collation.return_value = "utf8mb4_bin"
        with self.assertRaisesRegex(ops.BackupError, "排序规则"):
            ops.restore(self.mysql, self.target, self.bundle)
        self.mysql.load.assert_not_called()

    def test_partial_sql_failure_requires_new_database_and_cleans_new_files(self):
        ops.backup(self.mysql, self.source, self.bundle, "webstation:test")
        self.mysql.load.side_effect = ops.BackupError("fixture error")
        with self.assertRaisesRegex(ops.BackupError, "换新空库重试"):
            ops.restore(self.mysql, self.target, self.bundle)
        self.assertFalse(self.target.exists())
        self.assertEqual(list(self.root.glob(".webstation-restore-*")), [])

    def test_dump_includes_all_schema_but_only_persistent_rows(self):
        client = self.root / "client.cnf"
        client.touch(mode=0o600)
        mysql = ops.Mysql(client, "webstation_test_ops")
        mysql.run = Mock()
        mysql.dump(self.root / "test.sql")
        schema, rows = [call.args[1] for call in mysql.run.call_args_list]
        self.assertIn("--no-data", schema)
        self.assertTrue(set(ops.VOLATILE_TABLES).issubset(schema))
        self.assertIn("--no-create-info", rows)
        self.assertIn("flyway_schema_history", rows)
        self.assertFalse(set(ops.VOLATILE_TABLES).intersection(rows))
        self.assertFalse("--databases" in schema or "--databases" in rows)
        client.chmod(0o644)
        with self.assertRaises(ops.BackupError):
            ops.Mysql(client, "webstation_test_ops")


if __name__ == "__main__":
    unittest.main()
