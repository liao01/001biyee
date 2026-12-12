import unittest
from pathlib import Path

from tests.scripts.migration_specs import TRAVEL_PREFERENCE_MIGRATION as SPEC
from tests.scripts.mysql_migration_harness import run_sql_script, temporary_schema

MIGRATION = Path(__file__).resolve().parents[2] / "sql/migrations/20261201_travel_preference.sql"


class TravelPreferenceMigrationTests(unittest.TestCase):
    def test_dry_run_repeat_and_drift_protect_existing_data(self):
        with temporary_schema(SPEC) as (mysql, schema):
            mysql.execute("CREATE TABLE member (id BIGINT PRIMARY KEY) ENGINE=InnoDB", database=schema)
            run = lambda apply: run_sql_script(mysql, schema, MIGRATION, SPEC, apply=apply)
            self.assertIn("missing_table_count\t1", run(False))
            self.assertEqual("0", mysql.scalar(schema, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name='travel_preference'"))
            for _ in range(2):
                self.assertIn("schema_difference_count\t0", run(True))
            mysql.execute("INSERT INTO member VALUES (27)", database=schema)
            mysql.execute("INSERT INTO travel_preference VALUES (27, JSON_OBJECT('test','测试数据'))", database=schema)
            mysql.execute("ALTER TABLE travel_preference ADD COLUMN unexpected INT", database=schema)
            with self.assertRaisesRegex(RuntimeError, "Unexpected travel preference schema"):
                run(True)
            self.assertEqual("测试数据", mysql.scalar(schema, "SELECT JSON_UNQUOTE(JSON_EXTRACT(preference_json,'$.test')) FROM travel_preference WHERE member_id=27"))
