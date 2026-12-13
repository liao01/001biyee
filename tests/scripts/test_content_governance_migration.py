import unittest
from pathlib import Path

from tests.scripts.migration_specs import CONTENT_GOVERNANCE_MIGRATION as SPEC
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema

ROOT = Path(__file__).resolve().parents[2]
MIGRATION = ROOT / 'sql/migrations/20261213_content_governance.sql'
TABLES = ('content_governance_request', 'content_governance_resolution')


class ContentGovernanceMigrationTests(unittest.TestCase):
    def test_governance_dry_run_replay_and_drift(self):
        with temporary_schema(SPEC) as (mysql, schema):
            mysql.execute((ROOT / 'sql/travel_share.sql').read_text(encoding='utf-8'), database=schema)
            def structures():
                return [mysql.execute('SHOW CREATE TABLE ' + t, database=schema) for t in TABLES]
            def migrate(apply):
                return run_sql_script(mysql, schema, MIGRATION, SPEC, apply=apply)

            expected = structures()
            mysql.execute('DROP TABLE content_governance_resolution, content_governance_request', database=schema)
            self.assertRegex(migrate(False), r'2\s+0')
            self.assertRegex(migrate(True), r'2\s+0')
            self.assertRegex(migrate(True), r'0\s+0')
            self.assertEqual(expected, structures())
            mysql.execute("ALTER TABLE content_governance_request DROP INDEX uk_governance_report", database=schema)
            with self.assertRaises(RuntimeError):
                migrate(True)
