import unittest
from pathlib import Path

from tests.scripts.migration_specs import CONTENT_MODERATION_MIGRATION as SPEC
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema

ROOT = Path(__file__).resolve().parents[2]
MIGRATION = ROOT / 'sql/migrations/20261201_content_moderation.sql'
TABLES = ('content_moderation_case', 'content_moderation_decision')


class ContentModerationMigrationTests(unittest.TestCase):
    def bootstrap(self, mysql, schema):
        mysql.execute((ROOT / 'sql/travel_share.sql').read_text(encoding='utf-8'), database=schema)
        mysql.execute("DROP TABLE content_governance_resolution, content_governance_request", database=schema)

    def migrate(self, mysql, schema, apply=False):
        return run_sql_script(mysql, schema, MIGRATION, SPEC, apply=apply)

    def test_dry_run_apply_repeat_and_refuse_nonempty_drift(self):
        with temporary_schema(SPEC) as (mysql, schema):
            self.bootstrap(mysql, schema)
            expected = [mysql.execute('SHOW CREATE TABLE ' + table, database=schema) for table in TABLES]
            mysql.execute('DROP TABLE content_moderation_decision, content_moderation_case', database=schema)
            self.assertIn('missing_table_count', self.migrate(mysql, schema))
            self.assertEqual('0', mysql.scalar(schema, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name LIKE 'content_moderation_%'"))
            self.migrate(mysql, schema, True)
            self.migrate(mysql, schema, True)
            self.assertEqual(expected, [mysql.execute('SHOW CREATE TABLE ' + table, database=schema) for table in TABLES])
            mysql.execute("INSERT INTO member(id,name) VALUES (42,'测试数据-#29');"
                          "INSERT INTO content_moderation_case VALUES ('00000000-0000-0000-0000-000000000029',42,'POST','29',0,'{\"text\":\"测试数据-#29\"}','UNKNOWN','','','PENDING',NOW(3));"
                          "ALTER TABLE content_moderation_case MODIFY target_ref VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL", database=schema)
            with self.assertRaises(RuntimeError):
                self.migrate(mysql, schema, True)
            self.assertEqual('1', mysql.scalar(schema, "SELECT COUNT(*) FROM content_moderation_case WHERE id='00000000-0000-0000-0000-000000000029'"))

    def test_rejects_weakened_checks_and_foreign_keys(self):
        mutations = (
            "ALTER TABLE content_moderation_case DROP CHECK chk_moderation_kind; ALTER TABLE content_moderation_case ADD CONSTRAINT chk_moderation_kind CHECK (kind IN ('ITINERARY','TRAVELOGUE','POST','COMMENT','UNSAFE'))",
            "ALTER TABLE content_moderation_case DROP CHECK chk_moderation_risk; ALTER TABLE content_moderation_case ADD CONSTRAINT chk_moderation_risk CHECK (risk IN ('LOW ','HIGH','UNKNOWN'))",
            "ALTER TABLE content_moderation_case DROP CHECK chk_moderation_version; ALTER TABLE content_moderation_case ADD CONSTRAINT chk_moderation_version CHECK (source_version >= -1)",
            "ALTER TABLE content_moderation_decision DROP CHECK chk_moderation_decision_action; ALTER TABLE content_moderation_decision ADD CONSTRAINT chk_moderation_decision_action CHECK (action IN ('APPROVE','RESTRICT','DELETE','OTHER'))",
            "ALTER TABLE content_moderation_decision DROP FOREIGN KEY fk_moderation_decision_admin; ALTER TABLE content_moderation_decision ADD CONSTRAINT fk_moderation_decision_admin FOREIGN KEY (admin_user_id) REFERENCES user(id) ON DELETE CASCADE",
            "ALTER TABLE content_moderation_case DROP CHECK chk_moderation_state; ALTER TABLE content_moderation_case ADD CONSTRAINT chk_moderation_state CHECK (state IN ('PASSED','PENDING','APPROVED','RESTRICTED','DELETED','BYPASS'))",
            "ALTER TABLE content_moderation_case DROP INDEX idx_moderation_case_queue; ALTER TABLE content_moderation_case ADD INDEX idx_moderation_case_queue (created_at,state,id)",
            "ALTER TABLE content_moderation_case MODIFY risk VARCHAR(8) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL",
            "ALTER TABLE content_moderation_decision MODIFY command_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL",
            "ALTER TABLE content_moderation_decision DROP INDEX uk_moderation_decision_command",
            "ALTER TABLE content_moderation_decision DROP INDEX uk_moderation_decision_command, DROP COLUMN command_id",
        )
        for mutation in mutations:
            with self.subTest(mutation=mutation), temporary_schema(SPEC) as (mysql, schema):
                self.bootstrap(mysql, schema)
                mysql.execute(mutation, database=schema)
                with self.assertRaises(RuntimeError):
                    self.migrate(mysql, schema, True)

    def test_recovers_missing_decision_table_and_enforces_constraints(self):
        with temporary_schema(SPEC) as (mysql, schema):
            self.bootstrap(mysql, schema)
            expected = mysql.execute('SHOW CREATE TABLE content_moderation_decision', database=schema)
            mysql.execute('DROP TABLE content_moderation_decision', database=schema)
            self.assertRegex(self.migrate(mysql, schema), r'1\s+0\s+4\s+4')
            self.migrate(mysql, schema, True)
            self.assertEqual(expected, mysql.execute('SHOW CREATE TABLE content_moderation_decision', database=schema))
            mysql.execute("INSERT INTO member(id,name) VALUES (42,'测试数据-#29');"
                          "INSERT INTO user(id,login_name,password) VALUES (43,'test-moderation-29','test-only');"
                          "INSERT INTO content_moderation_case VALUES ('00000000-0000-0000-0000-000000000029',42,'POST','29',0,'{}','UNKNOWN','','','PENDING',NOW(3));"
                          "INSERT INTO content_moderation_decision(command_id,case_id,admin_user_id,action,reason,created_at) VALUES ('10000000-0000-0000-0000-000000000029','00000000-0000-0000-0000-000000000029',43,'RESTRICT','测试数据-#29',NOW(3));", database=schema)
            with self.assertRaises(RuntimeError):
                mysql.execute("INSERT INTO content_moderation_decision(command_id,case_id,admin_user_id,action,reason,created_at) VALUES ('10000000-0000-0000-0000-000000000029','00000000-0000-0000-0000-000000000029',43,'APPROVE','测试数据-#29',NOW(3))", database=schema)
            with self.assertRaises(RuntimeError):
                mysql.execute("UPDATE content_moderation_case SET risk='HIGH ' WHERE id='00000000-0000-0000-0000-000000000029'", database=schema)
            with self.assertRaises(RuntimeError):
                mysql.execute("DELETE FROM content_moderation_case WHERE id='00000000-0000-0000-0000-000000000029'", database=schema)
            self.assertEqual('1', mysql.scalar(schema, 'SELECT COUNT(*) FROM content_moderation_decision'))
