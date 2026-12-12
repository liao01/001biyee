import unittest
from pathlib import Path

from tests.scripts.migration_specs import COMMENT_MODERATION_VERSION_MIGRATION as SPEC
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema

ROOT = Path(__file__).resolve().parents[2]
MIGRATION = ROOT / 'sql/migrations/20261202_comment_moderation_version.sql'


class CommentModerationVersionMigrationTests(unittest.TestCase):
    def migrate(self, mysql, schema, apply=False):
        return run_sql_script(mysql, schema, MIGRATION, SPEC, apply=apply)

    def test_dry_run_upgrade_repeat_and_preserve_existing_rows(self):
        with temporary_schema(SPEC) as (mysql, schema):
            mysql.execute((ROOT / 'sql/travel_share.sql').read_text(encoding='utf-8'), database=schema)
            expected = mysql.execute('SHOW CREATE TABLE comment', database=schema)
            mysql.execute('ALTER TABLE comment DROP COLUMN moderation_version', database=schema)
            mysql.execute("INSERT INTO member(id,name) VALUES (42,'测试数据-#29'); INSERT INTO post(id,user_id,title,status) VALUES (43,42,'测试数据-#29','1'); INSERT INTO comment(id,post_id,user_id,content) VALUES (44,43,42,'测试数据-#29')", database=schema)
            self.migrate(mysql, schema)
            self.assertEqual('0', mysql.scalar(schema, "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='comment' AND column_name='moderation_version'"))
            self.migrate(mysql, schema, True)
            self.migrate(mysql, schema, True)
            self.assertEqual(expected, mysql.execute('SHOW CREATE TABLE comment', database=schema))
            self.assertEqual('0', mysql.scalar(schema, 'SELECT moderation_version FROM comment WHERE id=44'))
            self.assertEqual('测试数据-#29', mysql.scalar(schema, 'SELECT content FROM comment WHERE id=44'))

    def test_wrong_existing_version_column_is_not_overwritten(self):
        with temporary_schema(SPEC) as (mysql, schema):
            mysql.execute((ROOT / 'sql/travel_share.sql').read_text(encoding='utf-8'), database=schema)
            mysql.execute('ALTER TABLE comment MODIFY moderation_version INT NULL DEFAULT NULL', database=schema)
            with self.assertRaises(RuntimeError):
                self.migrate(mysql, schema, True)
            self.assertEqual('int', mysql.scalar(schema, "SELECT column_type FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='comment' AND column_name='moderation_version'"))
